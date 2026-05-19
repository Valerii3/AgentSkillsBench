"""Shared CLI entry point.

Each bench's `scripts/eval.py` calls `bench.cli.main(adapter)`. All flags
listed here are sourced from the koog-bench CLI (the most advanced of the
three). Adapters can register extra flags via `adapter.register_extra_args`.
"""
from __future__ import annotations

import argparse
import sys
import time

from .adapter import FrameworkAdapter
from .agents import _make_agents
from .docker_ops import build_image, docker_image_exists, log
from .rubric import SUCCESS_STATUSES, TaskResult, expand_task_ids
from .runner import run_one_task


def _build_argparser(adapter: FrameworkAdapter) -> argparse.ArgumentParser:
    ap = argparse.ArgumentParser(
        description=f"Run {adapter.name}-bench evaluation for one or more tasks.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=("Examples:\n"
                "  scripts/eval.py 00-demo\n"
                "  scripts/eval.py 00-demo 01-payment-status\n"
                "  scripts/eval.py all --agent codex\n"),
    )
    ap.add_argument("task_id", nargs="+",
                    help="one or more task folder names, or the literal "
                         "`all` to expand to every task in bench.config.yaml")
    # Agent registry: same three agents across all frameworks.
    # `agents` are imported here only to populate --agent's choices; the actual
    # AgentSpec lookup happens after parse_args (we need workspace_path which
    # comes from the adapter).
    _placeholder_agents = _make_agents("/placeholder")
    ap.add_argument("--agent", default="claude-code",
                    choices=sorted(_placeholder_agents.keys()),
                    help="coding agent to run (results land under results/<agent>/)")
    ap.add_argument("--skip-agent", action="store_true",
                    help="skip the agent run; score whatever is already in submission/")
    ap.add_argument("--keep-container", action="store_true",
                    help="don't stop the container at the end (only the LAST task's container is kept)")
    ap.add_argument("--no-cache-mount", action="store_true",
                    help="don't mount host dep cache (slower but fully isolated)")
    ap.add_argument("--agent-timeout", type=int, default=900,
                    help="seconds to allow the agent to work on each task (default 900)")
    ap.add_argument("--no-web", action="store_true",
                    help="block the agent container from reaching common code-hosting "
                         "domains (github, gitlab, bitbucket, ...) and dep mirrors by "
                         "blackholing them in /etc/hosts. The model API hostnames are "
                         "NOT blocked, so the agent CLI keeps working. Use this to "
                         "prevent the agent from `git clone`ing the framework's source "
                         "as a no-skills bypass.")
    ap.add_argument("--web-allow-from-skill", action="store_true",
                    help="apply the same /etc/hosts blackhole as --no-web but change "
                         "the prompt hint so the agent is told it may `curl`/`wget` "
                         "URLs explicitly named in its skill files or task instruction. "
                         "Mutually exclusive with --no-web.")
    ap.add_argument("--with-skill", default=None, metavar="PATH",
                    help="path to a skill folder (must contain SKILL.md) to install for "
                         "the agent run. The folder is copied into the sandbox at "
                         ".skill/<name>/ and bind-mounted at the agent's native skill "
                         "auto-discovery path (Claude: ~/.claude/skills/<name>/; codex: "
                         "~/.agents/skills/<name>/). Omit for the no-skill baseline.")
    ap.add_argument("--no-skill-hint", action="store_true",
                    help="when set together with --with-skill, do NOT append the "
                         "'Reference documentation … Read it before coding' line to "
                         "the instruction prompt, AND skip the workspace .skill/<name>/ "
                         "copy. The skill remains bind-mounted at the agent's native "
                         "auto-discovery path, so this measures whether the agent's CLI "
                         "discovers the skill on its own (Claude's matcher / codex's "
                         "skill loader) rather than because the prompt or workspace tree "
                         "advertises it. Ignored without --with-skill.")
    ap.add_argument("--with-docs", default=None, metavar="PATH",
                    help="path to a plain docs folder to copy into the sandbox. Unlike "
                         "--with-skill it requires no SKILL.md, performs no auto-discovery "
                         "bind-mount, and provides no CLI — the folder is just copied "
                         "into the workspace root under its own basename and a prompt "
                         "hint tells the agent where to find it.")
    ap.add_argument("--reasoning", default="medium", choices=("low", "medium", "high"),
                    help="reasoning effort for agents that expose one (codex: "
                         "model_reasoning_effort). Default 'medium'. 'low' cuts "
                         "reasoning-output tokens ~3-4× per turn — biggest single "
                         "cost lever for codex. Ignored by claude-code and mini-swe-agent.")
    ap.add_argument("--new-instruction", action="store_true",
                    help="use instruction_new.md (richer/refactored variant) instead of "
                         "the default instruction.md. The chosen file is still copied into "
                         "the sandbox as instruction.md, so the agent's view is unchanged.")
    ap.add_argument("--run-label", default=None,
                    help="optional label to segregate results when running the same agent "
                         "with different configurations (e.g. different models). When set, "
                         "results land under results/<agent>/<run-label>/ instead of "
                         "overwriting the default results/<agent>/. Each label gets its own "
                         "_reports/grades.csv so configurations stay comparable.")

    adapter.register_extra_args(ap)
    return ap


def main(adapter: FrameworkAdapter) -> int:
    ap = _build_argparser(adapter)
    args = ap.parse_args()

    if args.no_web and args.web_allow_from_skill:
        ap.error("--no-web and --web-allow-from-skill are mutually exclusive "
                 "(both manipulate the same /etc/hosts blackhole and prompt hint).")

    agents = _make_agents(adapter.workspace_path)
    agent = agents[args.agent]
    task_ids = expand_task_ids(args.task_id, adapter.bench_config_path)

    if not docker_image_exists(adapter.image_tag):
        build_image(adapter.image_tag, adapter.dockerfile, adapter.docker_context)

    sweep_started = time.time()
    results: list[TaskResult] = []
    failed_to_run: list[tuple[str, str]] = []   # (task_id, exception_msg)

    for i, tid in enumerate(task_ids, 1):
        log(f"[{i}/{len(task_ids)}] starting task: {tid}")
        try:
            results.append(run_one_task(tid, agent, adapter, args))
        except SystemExit as e:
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
            mark = ("PASS" if r.status in SUCCESS_STATUSES
                    and r.earned_points == r.total_points
                    else "PART" if r.earned_points > 0 else "FAIL")
            pct = round(100.0 * r.earned_points / r.total_points, 1) if r.total_points else 0.0
            print(f"  [{mark}] {r.task:<35s} {r.earned_points}/{r.total_points} "
                  f"({pct}%)  status={r.status}")
        for tid, err in failed_to_run:
            print(f"  [SKIP] {tid:<35s} (could not run: {err[:80]})")
        total_earned = sum(r.earned_points for r in results)
        total_max    = sum(r.total_points for r in results)
        overall_pct  = round(100.0 * total_earned / total_max, 1) if total_max else 0.0
        print(f"  {'-' * 60}")
        print(f"  OVERALL: {total_earned}/{total_max} ({overall_pct}%)")

    ok = all(r.status in SUCCESS_STATUSES for r in results) and not failed_to_run
    return 0 if ok else 1