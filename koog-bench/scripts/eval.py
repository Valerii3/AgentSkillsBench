#!/usr/bin/env python3
"""
End-to-end evaluation pipeline for koog-bench.

For each task:
  1. Validate task files exist
  2. Build/use Docker sandbox image
  3. Start container, mount koog-bench, copy instruction.md
  4. Run the chosen coding-agent CLI inside the container against the instruction
  5. Run `gradle :tasks:<id>:submissionTest` to grade
  6. Parse rubric.yaml, run each check, emit results/<agent>/<id>.rubric.json

Results are segregated per agent under `results/<agent>/...`, so multiple
agents (claude-code, codex, ...) can be benchmarked side by side and compared
via scripts/score.py.

Usage:
    scripts/eval.py 00-demo                          # one task
    scripts/eval.py 00-demo 01-payment-status        # several tasks
    scripts/eval.py all --agent codex                # every task in bench.config.yaml
    scripts/eval.py 00-demo --agent claude-code --keep-container
    scripts/eval.py 00-demo --skip-agent             # only score whatever is already in submission/

A failure in one task doesn't abort the sweep — the next task still runs, and a
final summary line lists which tasks passed/failed.

Requires:
    - docker
    - PyYAML
    - The agent's API key in env (unless --skip-agent):
        claude-code → ANTHROPIC_API_KEY
        codex       → OPENAI_API_KEY
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import shlex
import shutil
import subprocess
import sys
import threading
import time
from contextlib import contextmanager
from dataclasses import dataclass, asdict, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Literal

import yaml

# ---------------------------------------------------------------------------
# Paths & constants
# ---------------------------------------------------------------------------

Status = Literal["ok", "agent_failed", "scored_only"]
SUCCESS_STATUSES: frozenset[str] = frozenset({"ok", "scored_only"})

REPO_ROOT = Path(__file__).resolve().parent.parent       # koog-bench/
SCRIPTS   = REPO_ROOT / "scripts"
TASKS_DIR = REPO_ROOT / "tasks"
RESULTS   = REPO_ROOT / "results"

DOCKER_IMAGE         = "koog-bench-sandbox:latest"
WORKSPACE_PATH       = "/workspace/koog-bench"
CONTAINER_USER       = "dev"
GRADLE_TIMEOUT_SEC   = 600
DOCKER_OP_TIMEOUT    = 30           # docker cp / stop / short execs

INSTRUCTION_PREFIX = """\
You are a coding agent solving a single self-contained task.

RULES:
- Do NOT ask questions, do NOT plan out loud, do NOT request clarifications.
- Read the task spec from /tmp/task.md.
- Write your Kotlin source files into the existing `submission/src/main/kotlin/...` directory under the task folder.
- Do NOT modify any file outside `tasks/<task-id>/submission/`.
- Do NOT run gradle yourself; the harness will compile and grade after you stop.
- When finished, output a short (<=5 line) summary of what you wrote.

Task is at /tmp/task.md. The task folder is /workspace/koog-bench/tasks/{task_id}/.
Begin now.
"""


# ---------------------------------------------------------------------------
# Agent registry
# ---------------------------------------------------------------------------
#
# Each entry tells the harness how to (a) authenticate, (b) invoke the CLI
# non-interactively, and (c) collect transcripts for diagnostics.
#
# `build_run_cmd(quoted_instruction)` returns the inner shell pipeline that
# runs inside `docker exec ... bash -lc ...`. Keep it side-effect free except
# for piping output to /tmp/<agent>.out for snapshotting.
#
# If a CLI changes flags between versions, edit the matching entry — that's the
# only place per-agent invocation lives.

@dataclass(frozen=True)
class AgentSpec:
    name: str
    api_key_env: str                             # required env var unless --skip-agent
    forward_env_prefixes: tuple[str, ...]        # which host env vars to forward into the container
    model_env: str                               # main model env var (recorded in grades.csv)
    small_model_envs: tuple[str, ...] = ()       # fallback envs for the "small_model" csv column
    process_name: str = ""                       # `pgrep -x <name>` for liveness probe; empty disables poller
    sessions_dir: str = ""                       # container path with *.jsonl session files; "" disables collection
    # Folder name under results/<agent>/<task>/ where session JSONLs are stored.
    # Pinned per agent (not derived from name) so it stays stable when an agent's
    # display name changes (e.g. "claude-code" keeps "claude_thinking/").
    thinking_dirname: str = ""
    # If set, mount the agent's host config dir (e.g. ~/.codex) into the container
    # so credentials from `<agent> login` are available. Tuple of (host_subdir, container_path).
    host_config_mount: tuple[str, str] | None = None
    # Caller passes the already-quoted instruction string.
    build_run_cmd: "Callable[[str], str]" = None  # type: ignore[assignment]


AGENTS: dict[str, AgentSpec] = {
    "claude-code": AgentSpec(
        name="claude-code",
        api_key_env="ANTHROPIC_API_KEY",
        forward_env_prefixes=("ANTHROPIC_",),
        model_env="ANTHROPIC_MODEL",
        small_model_envs=("ANTHROPIC_DEFAULT_HAIKU_MODEL", "ANTHROPIC_SMALL_FAST_MODEL"),
        process_name="claude",
        sessions_dir="/home/dev/.claude/projects",
        thinking_dirname="claude_thinking",
        build_run_cmd=lambda quoted: (
            f"cd {WORKSPACE_PATH} && CI=true claude {quoted} "
            f"--dangerously-skip-permissions --print --verbose 2>&1 | tee /tmp/claude.out"
        ),
    ),
    "codex": AgentSpec(
        name="codex",
        api_key_env="OPENAI_API_KEY",
        forward_env_prefixes=("OPENAI_", "CODEX_"),
        model_env="OPENAI_MODEL",
        small_model_envs=("CODEX_SMALL_MODEL",),
        process_name="codex",
        sessions_dir="/home/dev/.codex/sessions",
        thinking_dirname="codex_thinking",
        # Intentionally NOT mounting ~/.codex from host — that would (a) drag in
        # every historical session JSONL and (b) force ChatGPT-account auth via
        # the host's auth.json. With no host mount, the container's ~/.codex
        # starts empty.
        #
        # Auth: `codex login --with-api-key` reads the key from stdin and writes
        # ~/.codex/auth.json with API-key auth (not ChatGPT), guaranteeing the
        # subsequent `codex exec` runs against the OpenAI API directly.
        #
        # `codex exec` is the non-interactive form; the bypass flag mirrors
        # claude's --dangerously-skip-permissions so it runs unattended.
        # `${OPENAI_MODEL:+--model "$OPENAI_MODEL"}` adds --model only when the
        # env var is set, so leaving OPENAI_MODEL unset uses codex's default.
        # If your installed codex version uses different flags, edit here.
        # `-c model_verbosity=medium` overrides the CLI default of `low`, which
        # gpt-5.2-codex rejects (only accepts `medium`). Other models accept
        # `medium` too, so this is a safe default. Adjust if you target a
        # model that only allows a different value.
        build_run_cmd=lambda quoted: (
            f'cd {WORKSPACE_PATH} && '
            f'printenv OPENAI_API_KEY | codex login --with-api-key && '
            f'CI=true codex exec --dangerously-bypass-approvals-and-sandbox '
            f'-c model_verbosity=medium '
            f'${{OPENAI_MODEL:+--model "$OPENAI_MODEL"}} '
            f'{quoted} 2>&1 | tee /tmp/codex.out'
        ),
    ),
}

# ---------------------------------------------------------------------------
# Result types
# ---------------------------------------------------------------------------

@dataclass
class CheckResult:
    id: str
    points: int
    passed: bool
    detail: str = ""


@dataclass
class TaskResult:
    task: str
    agent: str
    status: str                # "ok" | "agent_failed" | "scored_only"
    earned_points: int
    total_points: int
    duration_sec: float
    checks: list[CheckResult] = field(default_factory=list)


# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------

def log(msg: str) -> None:
    print(f"[eval] {msg}", flush=True)


_REDACT_KEYS = ("API_KEY", "TOKEN", "SECRET")


def _redact_for_log(token: str) -> str:
    """Redact `-e VAR=secret` style tokens so API keys don't land in stdout/logs."""
    if "=" in token:
        name, _, value = token.partition("=")
        if any(k in name.upper() for k in _REDACT_KEYS) and value:
            return f"{name}=***REDACTED***"
    return token


def run(cmd: list[str], **kwargs) -> subprocess.CompletedProcess:
    """Run a host-side command; raises on failure unless check=False."""
    log("$ " + " ".join(shlex.quote(_redact_for_log(c)) for c in cmd))
    return subprocess.run(cmd, **kwargs)


def docker_image_exists(image: str) -> bool:
    r = subprocess.run(
        ["docker", "image", "inspect", image],
        capture_output=True,
    )
    return r.returncode == 0


def build_image() -> None:
    log(f"Building docker image '{DOCKER_IMAGE}'...")
    run(
        ["docker", "build", "-t", DOCKER_IMAGE, "-f", str(SCRIPTS / "Dockerfile"), str(SCRIPTS)],
        check=True,
    )


# ---------------------------------------------------------------------------
# Container lifecycle
# ---------------------------------------------------------------------------

def start_container(task_id: str, agent: AgentSpec, mount_gradle_cache: bool, with_api_key: bool) -> str:
    """Start a long-running container with the repo mounted. Returns container id."""
    name = f"koog-bench-{agent.name}-{task_id}-{int(time.time())}"

    # Mount the koog-bench repo read-write.
    # Mount a host gradle cache dir so dependency downloads persist across runs.
    gradle_cache = Path.home() / ".koog-bench-gradle-cache"
    gradle_cache.mkdir(exist_ok=True)

    cmd = [
        "docker", "run", "-d", "--rm",
        "--name", name,
        "-v", f"{REPO_ROOT}:{WORKSPACE_PATH}",
        "-w", WORKSPACE_PATH,
        # cap resources to keep one rogue task from eating the host
        "--cpus", "2",
        "--memory", "4g",
    ]
    if mount_gradle_cache:
        cmd += ["-v", f"{gradle_cache}:/home/dev/.gradle"]
    if agent.host_config_mount:
        host_subdir, container_path = agent.host_config_mount
        host_path = Path.home() / host_subdir
        if host_path.exists():
            cmd += ["-v", f"{host_path}:{container_path}"]
            log(f"mounting host config: {host_path} → {container_path}")
        else:
            log(f"[warn] host config dir not found: {host_path} "
                f"(run `{agent.name} login` on host if the agent needs interactive auth)")
    if with_api_key:
        if not os.environ.get(agent.api_key_env):
            raise SystemExit(f"{agent.api_key_env} not set in env (use --skip-agent to bypass).")
        # Forward every env var matching this agent's prefixes (e.g. ANTHROPIC_*,
        # OPENAI_*). Lets the user pin models without editing this script.
        for k, v in os.environ.items():
            if any(k.startswith(p) for p in agent.forward_env_prefixes):
                cmd += ["-e", f"{k}={v}"]
                if k != agent.api_key_env:
                    shown = "***REDACTED***" if any(s in k.upper() for s in _REDACT_KEYS) else v
                    log(f"forwarding env: {k}={shown}")
    cmd += [DOCKER_IMAGE, "sleep", "infinity"]

    r = run(cmd, check=True, capture_output=True, text=True)
    cid = r.stdout.strip()
    log(f"container started: {cid[:12]} (name={name})")
    return cid


def stop_container(cid: str) -> None:
    log(f"stopping container {cid[:12]}")
    subprocess.run(["docker", "stop", cid], capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def docker_exec(cid: str, cmd: str, timeout: int = DOCKER_OP_TIMEOUT,
                capture: bool = True) -> subprocess.CompletedProcess:
    """Run a shell command inside the container as the dev user, in WORKSPACE_PATH."""
    full = ["docker", "exec", "-u", CONTAINER_USER, "-w", WORKSPACE_PATH,
            cid, "bash", "-lc", cmd]
    return subprocess.run(full, timeout=timeout, capture_output=capture, text=True)


def docker_cp_from(cid: str, src_in_container: str, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["docker", "cp", f"{cid}:{src_in_container}", str(dst)],
                   capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def _write_run_log(path: Path, r: subprocess.CompletedProcess) -> None:
    """Save stdout + stderr of a CompletedProcess to a single log file."""
    path.write_text((r.stdout or "") + "\n--- stderr ---\n" + (r.stderr or ""))


# ---------------------------------------------------------------------------
# Hide grader files from the agent
# ---------------------------------------------------------------------------
#
# tests/ contains shadow-tool definitions and assertions; solution/ is the
# golden answer. Either is enough to trivialize grading, so we move them
# outside the workspace for the duration of the agent run.

HIDE_SUBDIRS = ("tests", "solution")
# Must live on the bind-mounted host filesystem so a container crash between
# hide and restore leaves the moved directories intact on the host (otherwise
# they vanish with the container's writable layer). The next eval run's
# restore step will sweep up any leftovers from a prior crashed run.
HIDDEN_ROOT  = f"{WORKSPACE_PATH}/.koog-bench-hidden"


def _move_grader(cid: str, action: str) -> None:
    if action == "hide":
        cmd = (
            f"set -e; mkdir -p {HIDDEN_ROOT}; "
            f"for t in tasks/*/; do task=$(basename $t); "
            f"for d in {' '.join(HIDE_SUBDIRS)}; do "
            f'  if [ -d "$t$d" ]; then mkdir -p {HIDDEN_ROOT}/$task; '
            f'  mv "$t$d" {HIDDEN_ROOT}/$task/$d; fi; '
            f"done; done"
        )
    else:
        cmd = (
            f"set -e; [ -d {HIDDEN_ROOT} ] || exit 0; "
            f"for t in {HIDDEN_ROOT}/*/; do task=$(basename $t); "
            f"for d in {' '.join(HIDE_SUBDIRS)}; do "
            f'  if [ -d "$t$d" ]; then mv "$t$d" tasks/$task/$d; fi; '
            f"done; done; rm -rf {HIDDEN_ROOT}"
        )
    r = docker_exec(cid, cmd)
    if r.returncode != 0:
        log(f"[warn] {action}_grader_files failed: {r.stderr}")
    elif action == "hide":
        log(f"hid {len(HIDE_SUBDIRS)} subdir(s) per task at {HIDDEN_ROOT}")
    else:
        log("restored grader files")


@contextmanager
def hidden_grader_files(cid: str):
    _move_grader(cid, "hide")
    try:
        yield
    finally:
        _move_grader(cid, "restore")


# ---------------------------------------------------------------------------
# Live status poller
# ---------------------------------------------------------------------------

def _format_thinking_action(line: str) -> str | None:
    """Try to render one JSONL line from ~/.claude/projects/*.jsonl as a short status."""
    try:
        rec = json.loads(line)
    except (ValueError, json.JSONDecodeError):
        return None

    # Tool use entries
    msg = rec.get("message") or {}
    for content in msg.get("content", []) or []:
        if not isinstance(content, dict):
            continue
        if content.get("type") == "tool_use":
            tool = content.get("name", "?")
            inp = content.get("input") or {}
            for hint_key in ("file_path", "path", "command", "pattern", "url"):
                if hint_key in inp:
                    val = str(inp[hint_key])
                    if len(val) > 80:
                        val = val[:77] + "..."
                    return f"{tool}({hint_key}={val})"
            return f"{tool}()"
        if content.get("type") == "text":
            text = (content.get("text") or "").strip().splitlines()
            if text:
                first = text[0][:80]
                return f"text: {first}"
    return None


class StatusPoller(threading.Thread):
    """Background thread that prints a one-line status of what the agent is doing.

    Currently only formats Claude Code's JSONL session schema; for other agents
    it still proves liveness (process is up) but prints the raw tail line.
    """

    def __init__(self, cid: str, agent: AgentSpec, interval: float = 5.0):
        super().__init__(daemon=True)
        self.cid = cid
        self.agent = agent
        self.interval = interval
        self._stop_event = threading.Event()

    def stop(self) -> None:
        self._stop_event.set()

    def _poll(self) -> str | None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return None
        # One docker exec: check the agent process is alive and tail newest JSONL.
        # `pgrep -x <name>` avoids matching the wrapping shell or paths containing the name.
        # `find -printf` avoids relying on bash globstar.
        cmd = (
            f"pgrep -x {shlex.quote(self.agent.process_name)} >/dev/null || exit 0; "
            f"find {self.agent.sessions_dir} -name '*.jsonl' -printf '%T@ %p\\n' 2>/dev/null "
            "| sort -nr | head -1 | cut -d' ' -f2- "
            '| xargs -r tail -n 1'
        )
        try:
            r = subprocess.run(
                ["docker", "exec", "-u", CONTAINER_USER, self.cid, "bash", "-lc", cmd],
                capture_output=True, text=True, timeout=DOCKER_OP_TIMEOUT,
            )
        except subprocess.TimeoutExpired:
            return None
        return r.stdout.strip() or None

    def run(self) -> None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return
        last_status = ""
        while not self._stop_event.is_set():
            line = self._poll()
            if line:
                # Claude's JSONL has structured fields; codex's currently doesn't,
                # so fall back to a truncated raw tail so the user still sees liveness.
                status = _format_thinking_action(line) or line[:120]
            else:
                status = None
            if status and status != last_status:
                sys.stderr.write(f"\r[{self.agent.name}] {status:120s}")
                sys.stderr.flush()
                last_status = status
            self._stop_event.wait(self.interval)
        sys.stderr.write("\n")


# ---------------------------------------------------------------------------
# Stages
# ---------------------------------------------------------------------------

def validate_task(task_id: str) -> Path:
    task_dir = TASKS_DIR / task_id
    instr = task_dir / "instruction.md"
    rubric = task_dir / "rubric.yaml"
    if not instr.exists():
        raise SystemExit(f"missing instruction: {instr}")
    if not rubric.exists():
        raise SystemExit(f"missing rubric: {rubric}")
    return task_dir


def run_agent(cid: str, agent: AgentSpec, task_id: str, log_dir: Path, timeout_sec: int) -> bool:
    """Invoke the configured coding-agent CLI inside the container with the task instruction.

    Writes the full CLI transcript to log_dir/<agent>.log and copies any
    structured JSONL session stream to log_dir/<agent>_thinking/.
    """
    instruction_text = INSTRUCTION_PREFIX.format(task_id=task_id)

    # Copy instruction.md → /tmp/task.md inside container
    docker_exec(cid, f"cp tasks/{task_id}/instruction.md /tmp/task.md", capture=True)

    log_dir.mkdir(parents=True, exist_ok=True)
    log_path = log_dir / f"{agent.name}.log"
    log(f"running {agent.name} (timeout={timeout_sec}s); log → {log_path}")

    quoted = shlex.quote(instruction_text)
    cmd = agent.build_run_cmd(quoted)

    poller = StatusPoller(cid, agent)
    poller.start()
    timed_out = False
    try:
        result = subprocess.run(
            ["docker", "exec", "-u", CONTAINER_USER, "-w", WORKSPACE_PATH, cid, "bash", "-lc", cmd],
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
    collect_thinking_jsonls(cid, agent, thinking_dir)

    if timed_out:
        log_path.write_text(f"[TIMEOUT after {timeout_sec}s]\n")
        return False

    _write_run_log(log_path, result)
    if result.returncode != 0:
        log(f"{agent.name} exited with code {result.returncode} (see {log_path.name})")
        return False
    return True


def collect_thinking_jsonls(cid: str, agent: AgentSpec, dst_dir: Path) -> None:
    """Copy every *.jsonl session file from the agent's session dir to host."""
    if not agent.sessions_dir:
        return
    r = docker_exec(cid, f"find {agent.sessions_dir} -name '*.jsonl' 2>/dev/null")
    files = [f for f in r.stdout.splitlines() if f.strip()]
    if not files:
        log(f"no JSONL session files found in {agent.sessions_dir}")
        return

    dst_dir.mkdir(parents=True, exist_ok=True)
    for f in files:
        # flatten path: replace / with _ for a unique destination filename
        flat = f.lstrip("/").replace("/", "_")
        docker_cp_from(cid, f, dst_dir / flat)
    log(f"copied {len(files)} JSONL session file(s) → {dst_dir}")


# ---------------------------------------------------------------------------
# Rubric runner
# ---------------------------------------------------------------------------

def _gradle(cid: str, gradle_cmd: str, log_path: Path) -> subprocess.CompletedProcess:
    """Run a gradle command in the container, write its combined log, return result."""
    r = docker_exec(cid, f"gradle {gradle_cmd} --console=plain --no-daemon",
                    timeout=GRADLE_TIMEOUT_SEC)
    _write_run_log(log_path, r)
    return r


def build_sanity_check(cid: str, task_id: str, log_dir: Path) -> bool:
    """Compile the whole task end-to-end before grading.

    `compileSubmissionTestKotlin` transitively pulls in :harness:compileKotlin,
    :tasks:<id>:compileSubmissionKotlin, and the test source set — if it passes,
    any later rubric failure is a real grading failure, not a setup bug.
    """
    target = f":tasks:{task_id}:compileSubmissionTestKotlin"
    log(f"build sanity check: {target}")
    log_path = log_dir / "build_check.log"
    r = _gradle(cid, target, log_path)
    if r.returncode == 0:
        log("  build sanity check: OK")
        return True

    print()
    print("  ╔══════════════════════════════════════════════════════════════════╗")
    print("  ║  BUILD SANITY CHECK FAILED                                       ║")
    print("  ║  The project does not compile end-to-end. The rubric below may   ║")
    print("  ║  show failures that are setup/harness bugs, NOT agent bugs.      ║")
    print(f"  ║  Full log: {str(log_path.relative_to(REPO_ROOT)):<54s}║")
    print("  ╚══════════════════════════════════════════════════════════════════╝")
    _print_failure_tail("build_check", log_path, r.stdout or "", r.stderr or "")
    return False


def _print_failure_tail(check_id: str, log_path: Path, stdout: str, stderr: str,
                        max_lines: int = 30) -> None:
    # Prefer stderr (Gradle puts the actual error here), fall back to stdout.
    body = stderr.strip() or stdout.strip()
    if not body:
        return
    lines = body.splitlines()
    tail = lines[-max_lines:]
    print(f"\n  ┄┄ failure: {check_id}  (full log: {log_path.relative_to(REPO_ROOT)})")
    for ln in tail:
        print(f"  │ {ln}")
    if len(lines) > max_lines:
        print(f"  ┄┄ ({len(lines) - max_lines} earlier lines suppressed)")


def run_rubric(cid: str, task_id: str, task_dir: Path, log_dir: Path) -> list[CheckResult]:
    rubric = yaml.safe_load((task_dir / "rubric.yaml").read_text())
    results: list[CheckResult] = []

    for check in rubric["checks"]:
        cid_short = check["id"]
        kind = check["kind"]
        points = int(check["points"])
        log_path = log_dir / f"{cid_short}.log"

        if kind == "gradle":
            log(f"  rubric[{cid_short}] gradle: {check['command']}")
            r = _gradle(cid, check["command"], log_path)
            if r.returncode != 0:
                _print_failure_tail(cid_short, log_path, r.stdout or "", r.stderr or "")
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail="" if r.returncode == 0 else f"exit={r.returncode}  ({log_path.relative_to(REPO_ROOT)})",
            ))

        elif kind == "structural":
            pattern = check["grep_pattern"]
            grep_dir = check["grep_dir"]
            r = docker_exec(cid, f"rg --quiet -- {shlex.quote(pattern)} {shlex.quote(grep_dir)}")
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail=f"pattern={pattern}",
            ))

        else:
            results.append(CheckResult(
                id=cid_short, points=points, passed=False,
                detail=f"unsupported rubric kind: {kind}",
            ))

    return results


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def _expand_task_ids(task_ids: list[str]) -> list[str]:
    """Expand the literal `all` to every task id in bench.config.yaml. Preserves order
    and de-dupes."""
    if "all" not in task_ids:
        return list(dict.fromkeys(task_ids))
    cfg = REPO_ROOT / "bench.config.yaml"
    if not cfg.exists():
        raise SystemExit(f"`all` requested but {cfg} not found")
    data = yaml.safe_load(cfg.read_text()) or {}
    all_ids = [t["id"] for t in (data.get("tasks") or []) if t.get("id")]
    if not all_ids:
        raise SystemExit(f"no tasks listed in {cfg}")
    # Splice all_ids in where `all` appeared, preserving any other explicit ids.
    out: list[str] = []
    for t in task_ids:
        out.extend(all_ids if t == "all" else [t])
    return list(dict.fromkeys(out))


def agent_results_dir(agent_name: str, run_label: str | None) -> Path:
    """Where results for this (agent, run_label) live.

    No --run-label  → results/<agent>/                (back-compat default)
    --run-label NAME → results/<agent>/<NAME>/        (segregated per config)

    Use this for log_dir, rubric.json output, snapshots, and grades.csv so
    different runs (e.g. codex with two different models) don't overwrite
    each other.
    """
    base = RESULTS / agent_name
    return base / run_label if run_label else base


def run_one_task(task_id: str, agent: AgentSpec, args: argparse.Namespace) -> TaskResult:
    """Run the full eval pipeline for a single task. Returns its TaskResult."""
    task_dir = validate_task(task_id)
    started = time.time()
    results_root = agent_results_dir(agent.name, args.run_label)
    log_dir = results_root / task_id
    log_dir.mkdir(parents=True, exist_ok=True)

    cid = start_container(
        task_id,
        agent,
        mount_gradle_cache=not args.no_cache_mount,
        with_api_key=not args.skip_agent,
    )

    agent_ok = True
    build_check_ok = False
    checks: list[CheckResult] = []
    try:
        if not args.skip_agent:
            docker_exec(cid, f"rm -rf tasks/{task_id}/submission/src && "
                             f"mkdir -p tasks/{task_id}/submission/src/main/kotlin")
            # Wipe stale thinking JSONLs from prior runs so analyze_tokens.py
            # always reflects only the latest run for this (agent, task). Full
            # per-run history still lives in _reports/grades.csv.
            stale = log_dir / (agent.thinking_dirname or f"{agent.name}_thinking")
            if stale.exists():
                shutil.rmtree(stale)
            with hidden_grader_files(cid):
                agent_ok = run_agent(cid, agent, task_id, log_dir, args.agent_timeout)

        build_check_ok = build_sanity_check(cid, task_id, log_dir)
        log("running rubric checks...")
        checks = run_rubric(cid, task_id, task_dir, log_dir)

    finally:
        if not args.keep_container:
            stop_container(cid)
        else:
            log(f"container kept running: {cid}")

    earned = sum(c.points for c in checks if c.passed)
    total  = sum(c.points for c in checks)
    status: Status = "scored_only" if args.skip_agent else ("ok" if agent_ok else "agent_failed")

    result = TaskResult(
        task=task_id, agent=agent.name, status=status,
        earned_points=earned, total_points=total,
        duration_sec=round(time.time() - started, 1),
        checks=checks,
    )

    out_json = results_root / f"{task_id}.rubric.json"
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(asdict(result), indent=2))

    print()
    print(f"=== {task_id} ({agent.name}) ===")
    for c in checks:
        mark = "OK " if c.passed else "FAIL"
        print(f"  [{mark}] {c.id:35s} {c.points} pt   {c.detail}")
    build_note = "" if build_check_ok else "   ⚠ build sanity check FAILED — setup bug?"
    print(f"  TOTAL: {earned}/{total}   status={status}   duration={result.duration_sec}s{build_note}")
    print(f"  rubric  → {out_json.relative_to(REPO_ROOT)}")

    snapshot_submission(task_id, agent.name, args.run_label)
    append_grades_csv(agent, result, args.run_label)
    return result


def main() -> int:
    ap = argparse.ArgumentParser(
        description="Run koog-bench evaluation for one or more tasks.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=("Examples:\n"
                "  scripts/eval.py 00-demo\n"
                "  scripts/eval.py 00-demo 01-payment-status\n"
                "  scripts/eval.py all --agent codex\n"),
    )
    ap.add_argument("task_id", nargs="+",
                    help="one or more task folder names (e.g. 00-demo), or the literal "
                         "`all` to expand to every task in bench.config.yaml")
    ap.add_argument("--agent", default="claude-code", choices=sorted(AGENTS.keys()),
                    help="coding agent to run (results land under results/<agent>/)")
    ap.add_argument("--skip-agent", action="store_true",
                    help="skip the agent run; score whatever is already in submission/")
    ap.add_argument("--keep-container", action="store_true",
                    help="don't stop the container at the end (only the LAST task's container is kept)")
    ap.add_argument("--no-cache-mount", action="store_true",
                    help="don't mount host gradle cache (slower but fully isolated)")
    ap.add_argument("--agent-timeout", type=int, default=900,
                    help="seconds to allow the agent to work on each task (default 900)")
    ap.add_argument("--run-label", default=None,
                    help="optional label to segregate results when running the same agent "
                         "with different configurations (e.g. different models). When set, "
                         "results land under results/<agent>/<run-label>/ instead of "
                         "overwriting the default results/<agent>/. Each label gets its own "
                         "_reports/grades.csv so configurations stay comparable.")
    args = ap.parse_args()

    agent = AGENTS[args.agent]
    task_ids = _expand_task_ids(args.task_id)

    if not docker_image_exists(DOCKER_IMAGE):
        build_image()

    sweep_started = time.time()
    results: list[TaskResult] = []
    failed_to_run: list[tuple[str, str]] = []   # (task_id, exception_msg)

    for i, tid in enumerate(task_ids, 1):
        log(f"[{i}/{len(task_ids)}] starting task: {tid}")
        try:
            results.append(run_one_task(tid, agent, args))
        except SystemExit as e:
            # validate_task raises SystemExit on missing instruction/rubric.
            log(f"[error] task {tid} aborted: {e}")
            failed_to_run.append((tid, str(e)))
        except Exception as e:
            log(f"[error] task {tid} crashed: {e!r}")
            failed_to_run.append((tid, repr(e)))

    # Sweep summary (only when more than one task ran)
    if len(task_ids) > 1:
        print()
        print("=" * 70)
        print(f"SWEEP SUMMARY ({agent.name}, {len(task_ids)} tasks, "
              f"{round(time.time() - sweep_started, 1)}s total)")
        print("=" * 70)
        for r in results:
            mark = "PASS" if r.status in SUCCESS_STATUSES and r.earned_points == r.total_points else \
                   "PART" if r.earned_points > 0 else "FAIL"
            pct = round(100.0 * r.earned_points / r.total_points, 1) if r.total_points else 0.0
            print(f"  [{mark}] {r.task:<35s} {r.earned_points}/{r.total_points} ({pct}%)  status={r.status}")
        for tid, err in failed_to_run:
            print(f"  [SKIP] {tid:<35s} (could not run: {err[:80]})")
        total_earned = sum(r.earned_points for r in results)
        total_max    = sum(r.total_points for r in results)
        overall_pct  = round(100.0 * total_earned / total_max, 1) if total_max else 0.0
        print(f"  {'-' * 60}")
        print(f"  OVERALL: {total_earned}/{total_max} ({overall_pct}%)")

    return 0 if all(r.status in SUCCESS_STATUSES for r in results) and not failed_to_run else 1


def snapshot_submission(task_id: str, agent: str, run_label: str | None) -> None:
    """Copy the agent's submission tree + a unified diff vs golden into results/<agent>[/<run-label>]/<task>/."""
    sub_root  = TASKS_DIR / task_id / "submission"
    sol_root  = TASKS_DIR / task_id / "solution"
    results_root = agent_results_dir(agent, run_label)
    out_dir   = results_root / task_id / "submission"
    diff_path = results_root / task_id / "diff_vs_solution.diff"

    # Wipe any previous snapshot so we don't leave stale files mixed in.
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.parent.mkdir(parents=True, exist_ok=True)

    files = sorted(p for p in sub_root.rglob("*") if p.is_file() and p.name != ".gitkeep")
    if not files:
        print(f"  submission empty: nothing copied to {out_dir.relative_to(REPO_ROOT)}")
        return

    out_dir.mkdir(parents=True, exist_ok=True)
    total_lines = 0
    for src in files:
        rel = src.relative_to(sub_root)
        dst = out_dir / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        try:
            total_lines += sum(1 for _ in src.open("r", encoding="utf-8", errors="replace"))
        except OSError:
            pass

    print(f"  code    → {out_dir.relative_to(REPO_ROOT)}/  ({len(files)} file(s), {total_lines} lines)")

    # Diff vs golden, saved to file (no terminal spam).
    if sol_root.exists():
        try:
            r = subprocess.run(
                ["diff", "-ruN",
                 "--label", f"solution/{task_id}", "--label", f"submission/{task_id}",
                 str(sol_root), str(sub_root)],
                capture_output=True, text=True,
            )
        except FileNotFoundError:
            return  # no `diff` binary
        if r.stdout.strip():
            diff_path.write_text(r.stdout)
            n_lines = r.stdout.count("\n")
            print(f"  diff    → {diff_path.relative_to(REPO_ROOT)}  ({n_lines} lines vs golden)")
        else:
            # Identical — leave a marker file so it's obvious.
            diff_path.write_text("# submission is identical to golden solution\n")
            print(f"  diff    → identical to golden solution")


def append_grades_csv(agent: AgentSpec, result: TaskResult, run_label: str | None) -> None:
    """Append one row per run to results/<agent>[/<run-label>]/_reports/grades.csv (cumulative log)."""
    reports_dir = agent_results_dir(agent.name, run_label) / "_reports"
    reports_dir.mkdir(parents=True, exist_ok=True)
    csv_path = reports_dir / "grades.csv"

    earned = result.earned_points
    total  = result.total_points
    pct    = round(100.0 * earned / total, 1) if total else 0.0

    # Per-check pass map: id → "1"/"0"
    check_map = {c.id: ("1" if c.passed else "0") for c in result.checks}

    small_model = next(
        (os.environ[k] for k in agent.small_model_envs if os.environ.get(k)),
        "",
    )

    # We keep a stable schema across rows (extra check ids appear as new columns
    # automatically by rewriting the file when the column set changes).
    base_fields = [
        "timestamp_utc", "agent", "task", "status",
        "earned", "total", "percent", "duration_sec",
        "model", "small_model",
    ]
    check_fields = [f"check.{k}" for k in sorted(check_map)]
    new_row = {
        "timestamp_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "agent": agent.name,
        "task": result.task,
        "status": result.status,
        "earned": earned,
        "total": total,
        "percent": pct,
        "duration_sec": result.duration_sec,
        "model": os.environ.get(agent.model_env, ""),
        "small_model": small_model,
        **{f"check.{k}": v for k, v in check_map.items()},
    }

    # Read existing rows so we can grow the column set when a new check appears.
    existing_rows: list[dict] = []
    existing_fields: list[str] = []
    if csv_path.exists():
        with csv_path.open("r", newline="", encoding="utf-8") as f:
            reader = csv.DictReader(f)
            existing_fields = list(reader.fieldnames or [])
            existing_rows = list(reader)

    all_fields = list(dict.fromkeys(existing_fields + base_fields + check_fields))
    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=all_fields)
        writer.writeheader()
        for row in existing_rows:
            writer.writerow({k: row.get(k, "") for k in all_fields})
        writer.writerow({k: new_row.get(k, "") for k in all_fields})

    print(f"  grades  → {csv_path.relative_to(REPO_ROOT)}  (appended row {len(existing_rows)+1})")


if __name__ == "__main__":
    sys.exit(main())
