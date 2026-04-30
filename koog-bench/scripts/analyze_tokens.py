#!/usr/bin/env python3
"""
Aggregate token usage and duration from Claude Code session JSONLs.

Reads every `results/<agent>/<task>/claude_thinking/*.jsonl` produced by
`scripts/eval.py`, sums up the token fields under `message.usage`, and emits:

  - a pretty table to stdout
  - results/<agent>/_reports/token_report.csv
  - results/<agent>/_reports/token_report.json

Each line in those JSONL files looks like:
    {"type":"assistant","message":{"model":"claude-haiku-4-5-...",
        "usage":{"input_tokens":3,"cache_creation_input_tokens":16656,
                 "cache_read_input_tokens":0,"output_tokens":4}},
     "timestamp":"2026-04-29T01:49:17.444Z", ...}

Usage:
    scripts/analyze_tokens.py
    scripts/analyze_tokens.py --agent claude-code
    scripts/analyze_tokens.py --task 00-demo --by-model
"""
from __future__ import annotations

import argparse
import csv
import json
import sys
from collections import Counter, defaultdict
from dataclasses import dataclass, field, asdict
from datetime import datetime
from pathlib import Path

REPO_ROOT = Path(__file__).resolve().parent.parent
RESULTS_ROOT_DEFAULT = REPO_ROOT / "results"

USAGE_KEYS = (
    "input_tokens",
    "cache_creation_input_tokens",
    "cache_read_input_tokens",
    "output_tokens",
)


# ---------------------------------------------------------------------------
# Data types
# ---------------------------------------------------------------------------

@dataclass
class Usage:
    input_tokens: int = 0
    cache_creation_input_tokens: int = 0
    cache_read_input_tokens: int = 0
    output_tokens: int = 0

    def add(self, other: "Usage") -> None:
        for k in USAGE_KEYS:
            setattr(self, k, getattr(self, k) + getattr(other, k))

    @property
    def total(self) -> int:
        return sum(getattr(self, k) for k in USAGE_KEYS)


@dataclass
class TaskStats:
    task_id: str
    usage: Usage = field(default_factory=Usage)
    duration_sec: float = 0.0
    num_sessions: int = 0           # # of JSONL files (main + subagents)
    num_assistant_msgs: int = 0
    tool_calls: Counter = field(default_factory=Counter)
    by_model: dict[str, Usage] = field(default_factory=lambda: defaultdict(Usage))


# ---------------------------------------------------------------------------
# JSONL parsing
# ---------------------------------------------------------------------------

def parse_timestamp(s: str) -> datetime | None:
    if not s:
        return None
    try:
        return datetime.fromisoformat(s.replace("Z", "+00:00"))
    except (ValueError, TypeError):
        return None


def parse_jsonl(path: Path) -> tuple[Usage, dict[str, Usage], float, int, Counter]:
    """Walk one JSONL and return (total_usage, usage_by_model, duration, msg_count, tool_calls)."""
    total = Usage()
    by_model: dict[str, Usage] = defaultdict(Usage)
    timestamps: list[datetime] = []
    msg_count = 0
    tool_calls: Counter = Counter()

    with path.open(encoding="utf-8") as f:
        for raw in f:
            raw = raw.strip()
            if not raw:
                continue
            try:
                obj = json.loads(raw)
            except json.JSONDecodeError:
                continue

            ts = parse_timestamp(obj.get("timestamp", ""))
            if ts:
                timestamps.append(ts)

            msg = obj.get("message")
            if not isinstance(msg, dict):
                continue

            usage = msg.get("usage")
            if isinstance(usage, dict):
                u = Usage(**{k: int(usage.get(k, 0) or 0) for k in USAGE_KEYS})
                total.add(u)
                model = msg.get("model") or "unknown"
                by_model[model].add(u)

            if obj.get("type") == "assistant":
                msg_count += 1
                for c in msg.get("content", []) or []:
                    if isinstance(c, dict) and c.get("type") == "tool_use":
                        tool_calls[c.get("name", "?")] += 1

    duration = 0.0
    if len(timestamps) >= 2:
        duration = (max(timestamps) - min(timestamps)).total_seconds()
    return total, dict(by_model), duration, msg_count, tool_calls


# ---------------------------------------------------------------------------
# Discovery
# ---------------------------------------------------------------------------

def discover_tasks(results_root: Path, agent: str, task_filter: str | None) -> list[Path]:
    """Return list of <task_id> dirs under results/<agent>/ that contain claude_thinking/."""
    agent_dir = results_root / agent
    if not agent_dir.exists():
        sys.exit(f"results dir not found: {agent_dir}")

    task_dirs = []
    for p in sorted(agent_dir.iterdir()):
        if not p.is_dir() or p.name.startswith("_"):
            continue
        if task_filter and p.name != task_filter:
            continue
        if (p / "claude_thinking").exists():
            task_dirs.append(p)
    return task_dirs


def collect(task_dir: Path) -> TaskStats:
    stats = TaskStats(task_id=task_dir.name)
    jsonls = sorted((task_dir / "claude_thinking").glob("*.jsonl"))
    stats.num_sessions = len(jsonls)
    for p in jsonls:
        u, by_model, dur, n, tools = parse_jsonl(p)
        stats.usage.add(u)
        for m, mu in by_model.items():
            stats.by_model[m].add(mu)
        # duration: take max across files (sessions overlap)
        stats.duration_sec = max(stats.duration_sec, dur)
        stats.num_assistant_msgs += n
        stats.tool_calls.update(tools)
    return stats


# ---------------------------------------------------------------------------
# Formatting
# ---------------------------------------------------------------------------

def fmt_n(n: int) -> str:
    if n == 0:
        return f"{'—':>11}"
    return f"{n:>11,}"


def fmt_dur(s: float) -> str:
    if s <= 0:
        return f"{'—':>8}"
    s = int(s)
    h, rem = divmod(s, 3600)
    m, sec = divmod(rem, 60)
    if h:
        return f"{h}h{m:02d}m{sec:02d}s"
    if m:
        return f"{m}m{sec:02d}s"
    return f"{sec}s"


def render_table(rows: list[TaskStats]) -> str:
    headers = ["task", "input", "cache_create", "cache_read", "output", "total", "duration", "msgs", "files"]
    widths  = [22,    11,       12,             11,           11,       11,       8,          5,      5]

    out = []
    sep = "─" * (sum(widths) + 3 * len(widths) + 1)
    out.append(sep)
    out.append("│ " + " │ ".join(f"{h:^{w}}" for h, w in zip(headers, widths)) + " │")
    out.append(sep)

    totals = TaskStats(task_id="TOTAL")
    for r in rows:
        cells = [
            f"{r.task_id:<{widths[0]}}",
            fmt_n(r.usage.input_tokens),
            fmt_n(r.usage.cache_creation_input_tokens),
            fmt_n(r.usage.cache_read_input_tokens),
            fmt_n(r.usage.output_tokens),
            fmt_n(r.usage.total),
            f"{fmt_dur(r.duration_sec):>{widths[6]}}",
            f"{r.num_assistant_msgs:>{widths[7]}}",
            f"{r.num_sessions:>{widths[8]}}",
        ]
        out.append("│ " + " │ ".join(cells) + " │")
        totals.usage.add(r.usage)
        totals.duration_sec += r.duration_sec
        totals.num_assistant_msgs += r.num_assistant_msgs
        totals.num_sessions += r.num_sessions

    out.append(sep)
    out.append(
        "│ "
        + " │ ".join([
            f"{'TOTAL':<{widths[0]}}",
            fmt_n(totals.usage.input_tokens),
            fmt_n(totals.usage.cache_creation_input_tokens),
            fmt_n(totals.usage.cache_read_input_tokens),
            fmt_n(totals.usage.output_tokens),
            fmt_n(totals.usage.total),
            f"{fmt_dur(totals.duration_sec):>{widths[6]}}",
            f"{totals.num_assistant_msgs:>{widths[7]}}",
            f"{totals.num_sessions:>{widths[8]}}",
        ])
        + " │"
    )
    out.append(sep)
    return "\n".join(out)


def render_per_model(rows: list[TaskStats]) -> str:
    out = ["", "Per-model breakdown (across all tasks):"]
    agg: dict[str, Usage] = defaultdict(Usage)
    for r in rows:
        for m, u in r.by_model.items():
            agg[m].add(u)
    width_model = max((len(m) for m in agg), default=10)
    out.append(f"  {'model':<{width_model}}  {'input':>11} {'cache_cr':>11} {'cache_rd':>11} {'output':>11} {'total':>11}")
    out.append(f"  {'-'*width_model}  {'-'*11} {'-'*11} {'-'*11} {'-'*11} {'-'*11}")
    for m in sorted(agg):
        u = agg[m]
        out.append(
            f"  {m:<{width_model}}  "
            f"{fmt_n(u.input_tokens)} {fmt_n(u.cache_creation_input_tokens)} "
            f"{fmt_n(u.cache_read_input_tokens)} {fmt_n(u.output_tokens)} {fmt_n(u.total)}"
        )
    return "\n".join(out)


def render_tool_counts(rows: list[TaskStats]) -> str:
    agg: Counter = Counter()
    for r in rows:
        agg.update(r.tool_calls)
    if not agg:
        return ""
    out = ["", "Tool-call counts (across all tasks):"]
    for tool, n in agg.most_common():
        out.append(f"  {tool:<20s} {n:>5d}")
    return "\n".join(out)


# ---------------------------------------------------------------------------
# Output writers
# ---------------------------------------------------------------------------

def write_csv(path: Path, rows: list[TaskStats]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fields = [
        "task", "input_tokens", "cache_creation_input_tokens",
        "cache_read_input_tokens", "output_tokens", "total_tokens",
        "duration_seconds", "assistant_messages", "num_session_files",
    ]
    with path.open("w", newline="", encoding="utf-8") as f:
        w = csv.DictWriter(f, fieldnames=fields)
        w.writeheader()
        for r in rows:
            w.writerow({
                "task": r.task_id,
                "input_tokens": r.usage.input_tokens,
                "cache_creation_input_tokens": r.usage.cache_creation_input_tokens,
                "cache_read_input_tokens": r.usage.cache_read_input_tokens,
                "output_tokens": r.usage.output_tokens,
                "total_tokens": r.usage.total,
                "duration_seconds": int(r.duration_sec),
                "assistant_messages": r.num_assistant_msgs,
                "num_session_files": r.num_sessions,
            })


def write_json(path: Path, rows: list[TaskStats]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    summary = Usage()
    for r in rows:
        summary.add(r.usage)

    payload = {
        "summary": {
            **asdict(summary),
            "total_tokens": summary.total,
            "num_tasks": len(rows),
        },
        "tasks": {
            r.task_id: {
                "usage": asdict(r.usage),
                "total_tokens": r.usage.total,
                "duration_seconds": int(r.duration_sec),
                "assistant_messages": r.num_assistant_msgs,
                "num_session_files": r.num_sessions,
                "by_model": {m: asdict(u) for m, u in r.by_model.items()},
                "tool_calls": dict(r.tool_calls),
            }
            for r in rows
        },
    }
    path.write_text(json.dumps(payload, indent=2))


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--agent", default="claude-code", help="agent folder under results/ (default: claude-code)")
    ap.add_argument("--task", default=None, help="restrict to a single task id (e.g. 00-demo)")
    ap.add_argument("--results", type=Path, default=RESULTS_ROOT_DEFAULT, help="results root dir")
    ap.add_argument("--by-model", action="store_true", help="show per-model token breakdown")
    ap.add_argument("--tools", action="store_true", help="show tool-call counts")
    args = ap.parse_args()

    task_dirs = discover_tasks(args.results, args.agent, args.task)
    if not task_dirs:
        sys.exit(f"no task directories with claude_thinking/ found under {args.results}/{args.agent}/")

    rows = [collect(td) for td in task_dirs]

    print(render_table(rows))
    if args.by_model:
        print(render_per_model(rows))
    if args.tools:
        print(render_tool_counts(rows))

    reports_dir = args.results / args.agent / "_reports"
    csv_path  = reports_dir / "token_report.csv"
    json_path = reports_dir / "token_report.json"
    write_csv(csv_path, rows)
    write_json(json_path, rows)
    print(f"\nwrote {csv_path.relative_to(REPO_ROOT)}")
    print(f"wrote {json_path.relative_to(REPO_ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
