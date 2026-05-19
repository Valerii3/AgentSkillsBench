"""Per-task orchestration: two-phase Docker, skill injection, grader.

This is the shared entry point a framework adapter plugs into. The agent
phase mounts a sanitised workspace and runs the coding-agent CLI; the
grader phase mounts the framework's grader view and runs the rubric.
"""
from __future__ import annotations

import argparse
import shlex
import shutil
import subprocess
import time
from pathlib import Path

from .adapter import FrameworkAdapter
from .agents import AgentSpec
from .docker_ops import (
    CONTAINER_USER, block_external_web, docker_exec,
    log, start_container, stop_container, write_run_log,
)
from .rubric import (
    CheckResult, TaskResult, agent_results_dir, append_grades_csv,
    run_rubric, snapshot_submission, write_rubric_json,
)
from .skills import pick_network_hint, render_docs_hint, render_skill_hint
from .status_poller import StatusPoller
from .thinking_collector import collect_thinking_jsonls
from .workspace import (
    copy_docs_into_workspace, copy_skill_into_workspace,
    workspaces_root,
)


def _make_workspace(repo_root: Path, task_id: str) -> Path:
    """Materialise a fresh sandbox dir under <repo>/.eval-workspaces/."""
    root = workspaces_root(repo_root)
    root.mkdir(exist_ok=True)
    workspace = root / f"{task_id}-{int(time.time())}"
    if workspace.exists():
        shutil.rmtree(workspace)
    workspace.mkdir(parents=True)
    return workspace


def _run_agent(
    cid: str,
    agent: AgentSpec,
    adapter: FrameworkAdapter,
    task_id: str,
    log_dir: Path,
    timeout_sec: int,
    *,
    skill_src: Path | None,
    docs_src: Path | None,
    no_skill_hint: bool,
    no_web: bool,
    web_allow_from_skill: bool,
    reasoning: str,
) -> bool:
    """Invoke the configured coding-agent CLI inside the container.

    Writes the full CLI transcript to log_dir/<agent>.log and copies any
    structured JSONL session stream to log_dir/<agent>_thinking/.
    """
    # Channel-3 prompt hint for the skill. Bypasses the auto-discovery
    # matcher entirely. Suppressed when `no_skill_hint=True` so the run
    # measures whether the agent's CLI discovers the skill on its own
    # (Claude reads ~/.claude/skills/, codex reads ~/.agents/skills/ —
    # both bind-mounted by start_container).
    skill_hint = ""
    if skill_src is not None and not no_skill_hint:
        skill_hint = render_skill_hint(adapter.workspace_path, skill_src.name)
    docs_hint = ""
    if docs_src is not None:
        docs_hint = render_docs_hint(adapter.workspace_path, docs_src.name)
    network_hint = pick_network_hint(no_web, web_allow_from_skill)

    template = adapter.instruction_template()
    fmt_kwargs = dict(
        task_id=task_id,
        workspace_path=adapter.workspace_path,
        skill_hint=skill_hint,
        network_hint=network_hint,
    )
    if adapter.supports_docs_hint():
        fmt_kwargs["docs_hint"] = docs_hint
    instruction_text = template.format(**fmt_kwargs)

    # Copy instruction.md → /tmp/task.md inside container
    docker_exec(cid, f"cp tasks/{task_id}/instruction.md /tmp/task.md",
                adapter.workspace_path, capture=True)

    log_dir.mkdir(parents=True, exist_ok=True)
    log_path = log_dir / f"{agent.name}.log"
    log(f"running {agent.name} (timeout={timeout_sec}s); log → {log_path}")

    quoted = shlex.quote(instruction_text)
    cmd = agent.build_run_cmd(quoted, reasoning)

    poller = StatusPoller(cid, agent)
    poller.start()
    timed_out = False
    try:
        result = subprocess.run(
            ["docker", "exec", "-u", CONTAINER_USER,
             "-w", adapter.workspace_path,
             cid, "bash", "-lc", cmd],
            timeout=timeout_sec,
            capture_output=True,
            text=True,
        )
    except subprocess.TimeoutExpired:
        timed_out = True
        result = None
        log(f"{agent.name} TIMED OUT after {timeout_sec}s")
    finally:
        poller.stop()
        poller.join(timeout=2)

    # Always collect JSONL thinking stream — even on timeout/failure.
    thinking_dir = log_dir / (agent.thinking_dirname or f"{agent.name}_thinking")
    collect_thinking_jsonls(cid, agent, thinking_dir, adapter.workspace_path)

    if timed_out:
        log_path.write_text(f"[TIMEOUT after {timeout_sec}s]\n")
        return False

    write_run_log(log_path, result)
    if result.returncode != 0:
        log(f"{agent.name} exited with code {result.returncode} (see {log_path.name})")
        return False
    return True


def run_one_task(
    task_id: str,
    agent: AgentSpec,
    adapter: FrameworkAdapter,
    args: argparse.Namespace,
) -> TaskResult:
    """Run the full eval pipeline for a single task in two phases:

      1. Agent phase: spin up a container mounted on a *sanitised* workspace
         (built by the adapter; must exclude tests/, solution/, sibling tasks).
         The agent writes its submission inside that workspace.
      2. Grader phase: adapter stages the grader mount (either copying the
         submission back into the real repo or building a fresh grader tree).
         A fresh container runs the build sanity check and rubric.
    """
    # --new-instruction picks instruction_new.md when it exists; if a given
    # task hasn't been authored with an alternative variant yet, fall back to
    # the default so sweeps don't crash partway through.
    instruction_filename = adapter.instruction_filename_default
    if args.new_instruction:
        candidate = adapter.tasks_dir / task_id / "instruction_new.md"
        if candidate.exists():
            instruction_filename = "instruction_new.md"
        else:
            log(f"[--new-instruction] {candidate.name} not found for {task_id}, "
                f"falling back to {adapter.instruction_filename_default}")
    skill_src: Path | None = None
    if args.with_skill:
        skill_src = Path(args.with_skill).resolve()
        if not (skill_src / "SKILL.md").exists():
            raise SystemExit(f"--with-skill: {skill_src}/SKILL.md not found")
    docs_src: Path | None = None
    if args.with_docs:
        if not adapter.supports_docs_hint():
            raise SystemExit(
                f"--with-docs is not supported by the {adapter.name} adapter "
                "(its instruction template has no {docs_hint} slot)."
            )
        docs_src = Path(args.with_docs).resolve()
        if not docs_src.is_dir():
            raise SystemExit(f"--with-docs: {docs_src} is not a directory")
    task_dir = adapter.validate_task(task_id, instruction_filename)
    started = time.time()
    results_root = agent_results_dir(adapter.results_dir, agent.name, args.run_label)
    log_dir = results_root / task_id
    log_dir.mkdir(parents=True, exist_ok=True)

    agent_ok = True
    build_check_ok = False
    checks: list[CheckResult] = []
    workspace: Path | None = None
    grader_mount: Path | None = None
    agent_cid: str | None = None
    grader_cid: str | None = None

    try:
        # -- Agent phase ---------------------------------------------------
        if not args.skip_agent:
            # Wipe stale thinking JSONLs from prior runs so analyzers reflect
            # only the latest run for this (agent, task). Full per-run history
            # still lives in _reports/grades.csv.
            stale = log_dir / (agent.thinking_dirname or f"{agent.name}_thinking")
            if stale.exists():
                shutil.rmtree(stale)

            workspace = _make_workspace(adapter.repo_root, task_id)
            adapter.populate_agent_workspace(workspace, task_id, task_dir,
                                             instruction_filename)
            if instruction_filename != "instruction.md":
                log(f"using instruction variant: {instruction_filename} → sandbox/instruction.md")
            # Channel-1 skill copy (skipped under --no-skill-hint).
            if skill_src is not None and not args.no_skill_hint:
                copy_skill_into_workspace(workspace, skill_src)
            elif skill_src is not None and args.no_skill_hint:
                log("no-skill-hint: skipping workspace .skill/ copy "
                    "(auto-discovery via bind-mount only)")
            if docs_src is not None:
                copy_docs_into_workspace(workspace, docs_src)

            # Deliberately do NOT mount the framework dep cache into the
            # agent container — otherwise the agent can introspect compiled
            # framework jars and reverse-engineer the API (a "free skill"
            # for the no-skills baseline). The grader phase does compile,
            # with the cache, in a separate container.
            agent_cid = start_container(
                name=f"{adapter.name}-bench-{agent.name}-agent-{task_id}-{int(time.time())}",
                image_tag=adapter.image_tag,
                workspace_path=adapter.workspace_path,
                mount_source=workspace,
                memory_limit=adapter.memory_limit,
                cache_mount=None,
                with_api_key=True,
                agent=agent,
                skill_src=skill_src,
                forward_envs=True,
            )
            if args.no_web or args.web_allow_from_skill:
                block_external_web(agent_cid, adapter.extra_blocklist_hosts)
            try:
                agent_ok = _run_agent(
                    agent_cid, agent, adapter, task_id, log_dir,
                    args.agent_timeout,
                    skill_src=skill_src, docs_src=docs_src,
                    no_skill_hint=args.no_skill_hint,
                    no_web=args.no_web,
                    web_allow_from_skill=args.web_allow_from_skill,
                    reasoning=args.reasoning,
                )
            finally:
                if not args.keep_container:
                    stop_container(agent_cid)
                else:
                    log(f"agent container kept running: {agent_cid}")
                    log(f"agent workspace kept at: {workspace}")

        # -- Grader phase --------------------------------------------------
        adapter.clean_before_grading(task_id)
        grader_mount = adapter.stage_grader_mount(task_id, workspace)
        if grader_mount != adapter.repo_root:
            log(f"grader mount: {grader_mount}")
        grader_cid = start_container(
            name=f"{adapter.name}-bench-{agent.name}-grader-{task_id}-{int(time.time())}",
            image_tag=adapter.image_tag,
            workspace_path=adapter.workspace_path,
            mount_source=grader_mount,
            memory_limit=adapter.memory_limit,
            cache_mount=None if args.no_cache_mount else adapter.cache_mount,
            with_api_key=False,
            agent=agent,
            skill_src=None,
            forward_envs=False,
        )
        # Optional grader-side preparation (e.g. pip install -r requirements.txt
        # for langgraph). Treated as part of the build sanity check: if either
        # fails, downstream rubric checks will likely fail too.
        env_ok = adapter.prepare_grader_env(grader_cid, task_id, log_dir)
        build_check_ok = adapter.build_sanity_check(grader_cid, task_id, log_dir) and env_ok
        log("running rubric checks...")
        checks = run_rubric(grader_cid, task_id, task_dir, log_dir, adapter)

    finally:
        if grader_cid is not None:
            if not args.keep_container:
                stop_container(grader_cid)
            else:
                log(f"grader container kept running: {grader_cid}")
        if workspace is not None and not args.keep_container:
            shutil.rmtree(workspace, ignore_errors=True)
        if grader_mount is not None and not args.keep_container:
            adapter.cleanup_grader_mount(grader_mount)

    earned = sum(c.points for c in checks if c.passed)
    total  = sum(c.points for c in checks)
    status = "scored_only" if args.skip_agent else ("ok" if agent_ok else "agent_failed")

    result = TaskResult(
        task=task_id, agent=agent.name, status=status,
        earned_points=earned, total_points=total,
        duration_sec=round(time.time() - started, 1),
        checks=checks,
    )

    out_json = write_rubric_json(result, args.run_label, adapter)

    print()
    print(f"=== {task_id} ({agent.name}) ===")
    for c in checks:
        mark = "OK " if c.passed else "FAIL"
        print(f"  [{mark}] {c.id:35s} {c.points} pt   {c.detail}")
    build_note = "" if build_check_ok else "   ⚠ build sanity check FAILED — setup bug?"
    print(f"  TOTAL: {earned}/{total}   status={status}   "
          f"duration={result.duration_sec}s{build_note}")
    print(f"  rubric  → {out_json.relative_to(adapter.repo_root)}")

    snapshot_submission(task_id, agent.name, args.run_label, adapter, workspace)
    append_grades_csv(agent, result, args.run_label, adapter)
    return result