#!/usr/bin/env python3
"""
Check whether a coding-agent run actually opened a skill's SKILL.md and
whether it invoked `npx`. Surfaces the gap between a skill being *available*
in the developer prompt and the agent *using* it.

Heuristics:
- skill_advertised: the run's transcript mentions `skills/<name>` or
  `name: <name>` anywhere (catches the developer-prompt skills_instructions block).
- skill_read: the agent issued a tool call whose arguments reference
  `skills/<name>/SKILL.md` or `skills/<name>/references` (i.e., a real read).
- npx_calls: tool calls whose arguments contain the token `npx`.

Works on both codex (`codex_thinking/*.jsonl`, `function_call`/`local_shell_call`)
and Claude Code (`claude_thinking/*.jsonl`, `message.content[].type == 'tool_use'`).

Examples:
    scripts/check_skill_use.py --run-label gpt-5.4-with-scaffold \\
        --skill koog-agent-scaffolding

    scripts/check_skill_use.py --agent claude-code \\
        --run-label haiku-with-skill --skill koog
"""
from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
RESULTS_ROOT_DEFAULT = REPO_ROOT / "results"

THINKING_DIR = {"codex": "codex_thinking", "claude-code": "claude_thinking"}


def iter_tool_calls(path: Path, agent: str):
    """Yield (tool_name, args_as_string) for every tool call in one JSONL.
    Lines that represent the developer/system prompt are skipped — we only
    want what the agent itself did."""
    with path.open(encoding="utf-8", errors="replace") as f:
        for raw in f:
            raw = raw.strip()
            if not raw:
                continue
            try:
                o = json.loads(raw)
            except json.JSONDecodeError:
                continue

            if agent == "codex":
                p = o.get("payload") or {}
                if p.get("type") in ("function_call", "local_shell_call",
                                     "custom_tool_call"):
                    args = (p.get("arguments") or p.get("action")
                            or p.get("input") or "")
                    if isinstance(args, (dict, list)):
                        args = json.dumps(args)
                    yield p.get("name") or p.get("type"), str(args)
            else:  # claude-code
                msg = o.get("message")
                if not isinstance(msg, dict):
                    continue
                for c in msg.get("content") or []:
                    if isinstance(c, dict) and c.get("type") == "tool_use":
                        yield c.get("name") or "?", json.dumps(c.get("input") or {})


def check_task(task_dir: Path, agent: str, skill: str) -> dict:
    sub = THINKING_DIR.get(agent, f"{agent}_thinking")
    jsonls = sorted((task_dir / sub).glob("*.jsonl"))
    needle_skill = f"skills/{skill}/SKILL.md"
    needle_refs = f"skills/{skill}/references"
    advertised = False
    skill_reads = 0
    npx_calls = 0
    npx_with_skill_cli = 0
    tool_calls = 0

    for jl in jsonls:
        text = jl.read_text(encoding="utf-8", errors="replace")
        if f"name: {skill}" in text or f"skills/{skill}" in text:
            advertised = True

        for _, args in iter_tool_calls(jl, agent):
            tool_calls += 1
            if needle_skill in args or needle_refs in args:
                skill_reads += 1
            if "npx" in args:
                npx_calls += 1
                # specific to this skill: did the npx call mention koog-gen?
                if "koog-gen" in args:
                    npx_with_skill_cli += 1

    return {
        "task": task_dir.name,
        "files": len(jsonls),
        "tool_calls": tool_calls,
        "advertised": advertised,
        "skill_reads": skill_reads,
        "npx_calls": npx_calls,
        "npx_koog_gen": npx_with_skill_cli,
    }


def discover_tasks(run_root: Path, agent: str) -> list[Path]:
    if not run_root.exists():
        sys.exit(f"run dir not found: {run_root}")
    sub = THINKING_DIR.get(agent, f"{agent}_thinking")
    out = []
    for p in sorted(run_root.iterdir()):
        if not p.is_dir() or p.name.startswith("_"):
            continue
        if (p / sub).exists():
            out.append(p)
    return out


def render(rows: list[dict]) -> str:
    headers = ["task", "advert", "read", "npx", "npx-koog", "calls", "files"]
    widths = [38, 6, 4, 3, 8, 5, 5]
    sep = "  " + "  ".join("-" * w for w in widths)
    lines = [
        "  " + "  ".join(f"{h:<{w}}" for h, w in zip(headers, widths)),
        sep,
    ]

    def cell(v) -> str:
        if isinstance(v, bool):
            return "yes" if v else "no"
        return str(v)

    for r in rows:
        cells = [
            r["task"],
            cell(r["advertised"]),
            r["skill_reads"],
            r["npx_calls"],
            r["npx_koog_gen"],
            r["tool_calls"],
            r["files"],
        ]
        lines.append("  " + "  ".join(f"{cell(c):<{w}}" for c, w in zip(cells, widths)))

    # totals
    lines.append(sep)
    tot = {
        "advert": sum(1 for r in rows if r["advertised"]),
        "read":  sum(1 for r in rows if r["skill_reads"] > 0),
        "npx":   sum(1 for r in rows if r["npx_calls"] > 0),
        "npx_k": sum(1 for r in rows if r["npx_koog_gen"] > 0),
    }
    n = len(rows)
    summary = (f"  used skill (any read): {tot['read']}/{n}    "
               f"npx ran: {tot['npx']}/{n}    "
               f"npx koog-gen: {tot['npx_k']}/{n}    "
               f"advertised: {tot['advert']}/{n}")
    lines.append(summary)
    return "\n".join(lines)


def main() -> int:
    ap = argparse.ArgumentParser(
        description=__doc__,
        formatter_class=argparse.RawDescriptionHelpFormatter,
    )
    ap.add_argument("--results", type=Path, default=RESULTS_ROOT_DEFAULT,
                    help="results root (default: ./results)")
    ap.add_argument("--agent", default="codex", choices=sorted(THINKING_DIR),
                    help="which agent's session files to read (default: codex)")
    ap.add_argument("--run-label", required=True,
                    help="run label under results/<agent>/, e.g. gpt-5.4-with-scaffold")
    ap.add_argument("--skill", required=True,
                    help="skill name to check (folder under skills/), e.g. koog-agent-scaffolding")
    ap.add_argument("--task", default=None,
                    help="restrict to one task id (e.g. 01-payment-status)")
    ap.add_argument("--json", action="store_true",
                    help="emit JSON instead of a table")
    args = ap.parse_args()

    run_root = args.results / args.agent / args.run_label
    tasks = discover_tasks(run_root, args.agent)
    if args.task:
        tasks = [t for t in tasks if t.name == args.task]
    if not tasks:
        sys.exit(f"no tasks with {THINKING_DIR[args.agent]}/ under {run_root}")

    rows = [check_task(t, args.agent, args.skill) for t in tasks]

    if args.json:
        print(json.dumps({"run": str(run_root), "skill": args.skill,
                          "agent": args.agent, "tasks": rows}, indent=2))
    else:
        print(f"\nrun:   {run_root.relative_to(REPO_ROOT) if run_root.is_relative_to(REPO_ROOT) else run_root}")
        print(f"skill: {args.skill}")
        print(f"agent: {args.agent}\n")
        print(render(rows))

    return 0


if __name__ == "__main__":
    sys.exit(main())
