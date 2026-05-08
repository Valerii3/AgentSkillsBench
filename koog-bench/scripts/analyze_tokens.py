#!/usr/bin/env python3
"""
Aggregate token usage and duration from coding-agent session JSONLs.

Supports both Claude Code (`claude_thinking/*.jsonl`) and OpenAI Codex
(`codex_thinking/*.jsonl`) session formats — the schemas are different but
both expose per-turn token usage, model, and tool calls. Output is normalized
into a common schema:

  - a pretty table to stdout
  - results/<agent>/_reports/token_report.csv
  - results/<agent>/_reports/token_report.json

Schema differences handled internally:
  Claude:  per-message `message.usage.{input_tokens,cache_creation_input_tokens,
           cache_read_input_tokens,output_tokens}` — ADDITIVE across messages.
  Codex:   `event_msg / token_count / info.total_token_usage` is CUMULATIVE,
           so we take the LAST one. `cached_input_tokens` is a subset of
           `input_tokens` (already counted in input), so we subtract it out
           when populating the normalized `input_tokens` field. `reasoning_
           output_tokens` is codex-only.

Usage:
    scripts/analyze_tokens.py                          # default --agent claude-code
    scripts/analyze_tokens.py --agent codex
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
    "reasoning_output_tokens",
)

# Maps an agent name to the subdirectory holding its session JSONLs. Pinned per
# agent rather than derived (so renaming the agent display name doesn't break
# already-collected data). Mirrors `AgentSpec.thinking_dirname` in eval.py.
THINKING_DIRS: dict[str, str] = {
    "claude-code": "claude_thinking",
    "codex": "codex_thinking",
}


# ---------------------------------------------------------------------------
# Data types
# ---------------------------------------------------------------------------

@dataclass
class Usage:
    input_tokens: int = 0
    cache_creation_input_tokens: int = 0
    cache_read_input_tokens: int = 0
    output_tokens: int = 0
    reasoning_output_tokens: int = 0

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


def parse_jsonl(path: Path, agent: str) -> tuple[Usage, dict[str, Usage], float, int, Counter]:
    """Walk one JSONL and return (total_usage, usage_by_model, duration, msg_count, tool_calls).

    Dispatches to the agent-specific parser based on JSONL schema.
    """
    if agent == "codex":
        return _parse_codex_jsonl(path)
    return _parse_claude_jsonl(path)


def _parse_claude_jsonl(path: Path) -> tuple[Usage, dict[str, Usage], float, int, Counter]:
    """Claude Code: usage is per-message and ADDITIVE."""
    total = Usage()
    by_model: dict[str, Usage] = defaultdict(Usage)
    timestamps: list[datetime] = []
    msg_count = 0
    tool_calls: Counter = Counter()

    # Claude doesn't emit reasoning_output_tokens; constructing Usage with only
    # the fields it does emit avoids "unexpected keyword arg" in the future if
    # the schema gains new fields we don't know about.
    claude_keys = ("input_tokens", "cache_creation_input_tokens",
                   "cache_read_input_tokens", "output_tokens")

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
                u = Usage(**{k: int(usage.get(k, 0) or 0) for k in claude_keys})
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


def _parse_codex_jsonl(path: Path) -> tuple[Usage, dict[str, Usage], float, int, Counter]:
    """Codex: usage is CUMULATIVE in `event_msg / token_count / info.total_token_usage`.

    We take the latest cumulative count rather than summing. `cached_input_tokens`
    is a subset of `input_tokens`, so for the normalized schema we subtract it out
    of `input_tokens` and store it under `cache_read_input_tokens`.
    """
    last_total: dict | None = None
    model = "unknown"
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

            t = obj.get("type")
            payload = obj.get("payload")
            if not isinstance(payload, dict):
                continue
            ptype = payload.get("type")

            if t == "turn_context":
                model = payload.get("model") or model
            elif t == "session_meta":
                # session_meta has model_provider; sometimes turn_context isn't emitted.
                model = payload.get("model") or model

            elif t == "event_msg" and ptype == "token_count":
                info = payload.get("info") or {}
                tt = info.get("total_token_usage")
                if isinstance(tt, dict):
                    last_total = tt
            elif t == "event_msg" and ptype == "agent_message":
                msg_count += 1

            elif t == "response_item" and ptype in ("function_call", "custom_tool_call",
                                                    "local_shell_call"):
                tool_calls[payload.get("name") or ptype] += 1

    if last_total:
        input_total = int(last_total.get("input_tokens", 0) or 0)
        cached      = int(last_total.get("cached_input_tokens", 0) or 0)
        output      = int(last_total.get("output_tokens", 0) or 0)
        reasoning   = int(last_total.get("reasoning_output_tokens", 0) or 0)
        usage = Usage(
            input_tokens=max(0, input_total - cached),  # un-cached prompt only
            cache_creation_input_tokens=0,              # codex has no cache-write counter
            cache_read_input_tokens=cached,
            output_tokens=output,
            reasoning_output_tokens=reasoning,
        )
    else:
        usage = Usage()

    by_model: dict[str, Usage] = {}
    if usage.total:
        by_model[model] = usage

    duration = 0.0
    if len(timestamps) >= 2:
        duration = (max(timestamps) - min(timestamps)).total_seconds()
    return usage, by_model, duration, msg_count, tool_calls


# ---------------------------------------------------------------------------
# Discovery
# ---------------------------------------------------------------------------

def thinking_dirname(agent: str) -> str:
    """Folder name under results/<agent>/<task>/ that holds session JSONLs."""
    return THINKING_DIRS.get(agent, f"{agent}_thinking")


def agent_results_dir(results_root: Path, agent: str, run_label: str | None) -> Path:
    """Mirror eval.py: results/<agent>/[<run-label>/]. With no label, use the
    default agent folder; with a label, scope to that labeled run."""
    base = results_root / agent
    return base / run_label if run_label else base


def discover_tasks(results_root: Path, agent: str, run_label: str | None,
                   task_filter: str | None) -> list[Path]:
    """Return list of <task_id> dirs under results/<agent>[/<run-label>]/ that
    contain the agent's thinking dir."""
    agent_dir = agent_results_dir(results_root, agent, run_label)
    if not agent_dir.exists():
        sys.exit(f"results dir not found: {agent_dir}")

    sub = thinking_dirname(agent)
    task_dirs = []
    for p in sorted(agent_dir.iterdir()):
        if not p.is_dir() or p.name.startswith("_"):
            continue
        if task_filter and p.name != task_filter:
            continue
        if (p / sub).exists():
            task_dirs.append(p)
    return task_dirs


def collect(task_dir: Path, agent: str) -> TaskStats:
    stats = TaskStats(task_id=task_dir.name)
    jsonls = sorted((task_dir / thinking_dirname(agent)).glob("*.jsonl"))
    # Claude Code can produce two JSONLs for the same run: the persistent
    # session log under ~/.claude/projects/ (rich schema) AND a stream-json
    # dump from `--output-format stream-json` (lean schema). They share the
    # same assistant messages and identical input/cache token counts, so
    # parsing both double-counts. Drop the stream-json dump when the
    # projects-dir log is present; keep it as the only source otherwise.
    if agent == "claude-code":
        has_projects_log = any("claude_projects" in p.name for p in jsonls)
        if has_projects_log:
            jsonls = [p for p in jsonls if p.name != "tmp_claude.out.jsonl"]
    stats.num_sessions = len(jsonls)
    for p in jsonls:
        u, by_model, dur, n, tools = parse_jsonl(p, agent)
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
    # Show the reasoning column only when at least one row has nonzero reasoning
    # tokens (so claude-only reports stay narrow).
    show_reasoning = any(r.usage.reasoning_output_tokens for r in rows)

    headers = ["task", "input", "cache_create", "cache_read", "output"]
    widths  = [22,    11,       12,             11,           11]
    if show_reasoning:
        headers.append("reasoning"); widths.append(11)
    headers += ["total", "duration", "msgs", "files"]
    widths  += [11,      8,          5,      5]

    def row_cells(label: str, u: Usage, dur: float, msgs: int, files: int) -> list[str]:
        cells = [
            f"{label:<{widths[0]}}",
            fmt_n(u.input_tokens),
            fmt_n(u.cache_creation_input_tokens),
            fmt_n(u.cache_read_input_tokens),
            fmt_n(u.output_tokens),
        ]
        if show_reasoning:
            cells.append(fmt_n(u.reasoning_output_tokens))
        cells += [
            fmt_n(u.total),
            f"{fmt_dur(dur):>{widths[-3]}}",
            f"{msgs:>{widths[-2]}}",
            f"{files:>{widths[-1]}}",
        ]
        return cells

    out = []
    sep = "─" * (sum(widths) + 3 * len(widths) + 1)
    out.append(sep)
    out.append("│ " + " │ ".join(f"{h:^{w}}" for h, w in zip(headers, widths)) + " │")
    out.append(sep)

    totals = TaskStats(task_id="TOTAL")
    for r in rows:
        out.append("│ " + " │ ".join(row_cells(r.task_id, r.usage, r.duration_sec,
                                                r.num_assistant_msgs, r.num_sessions)) + " │")
        totals.usage.add(r.usage)
        totals.duration_sec += r.duration_sec
        totals.num_assistant_msgs += r.num_assistant_msgs
        totals.num_sessions += r.num_sessions

    out.append(sep)
    out.append("│ " + " │ ".join(row_cells("TOTAL", totals.usage, totals.duration_sec,
                                            totals.num_assistant_msgs, totals.num_sessions)) + " │")
    out.append(sep)
    return "\n".join(out)


def render_per_model(rows: list[TaskStats]) -> str:
    agg: dict[str, Usage] = defaultdict(Usage)
    for r in rows:
        for m, u in r.by_model.items():
            agg[m].add(u)
    show_reasoning = any(u.reasoning_output_tokens for u in agg.values())

    out = ["", "Per-model breakdown (across all tasks):"]
    width_model = max((len(m) for m in agg), default=10)
    cols = ["input", "cache_cr", "cache_rd", "output"]
    if show_reasoning:
        cols.append("reasoning")
    cols.append("total")
    header = f"  {'model':<{width_model}}  " + " ".join(f"{c:>11}" for c in cols)
    out.append(header)
    out.append(f"  {'-'*width_model}  " + " ".join("-" * 11 for _ in cols))
    for m in sorted(agg):
        u = agg[m]
        cells = [u.input_tokens, u.cache_creation_input_tokens,
                 u.cache_read_input_tokens, u.output_tokens]
        if show_reasoning:
            cells.append(u.reasoning_output_tokens)
        cells.append(u.total)
        out.append(f"  {m:<{width_model}}  " + " ".join(fmt_n(c) for c in cells))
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
        "cache_read_input_tokens", "output_tokens", "reasoning_output_tokens",
        "total_tokens",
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
                "reasoning_output_tokens": r.usage.reasoning_output_tokens,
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
    ap.add_argument("--run-label", default=None,
                    help="optional run label to scope the report to results/<agent>/<run-label>/ "
                         "(matches eval.py's --run-label). Without it, uses results/<agent>/.")
    ap.add_argument("--by-model", action="store_true", help="show per-model token breakdown")
    ap.add_argument("--tools", action="store_true", help="show tool-call counts")
    args = ap.parse_args()

    task_dirs = discover_tasks(args.results, args.agent, args.run_label, args.task)
    if not task_dirs:
        sub = thinking_dirname(args.agent)
        scope = agent_results_dir(args.results, args.agent, args.run_label)
        sys.exit(f"no task directories with {sub}/ found under {scope}/")

    rows = [collect(td, args.agent) for td in task_dirs]

    print(render_table(rows))
    if args.by_model:
        print(render_per_model(rows))
    if args.tools:
        print(render_tool_counts(rows))

    reports_dir = agent_results_dir(args.results, args.agent, args.run_label) / "_reports"
    csv_path  = reports_dir / "token_report.csv"
    json_path = reports_dir / "token_report.json"
    write_csv(csv_path, rows)
    write_json(json_path, rows)
    print(f"\nwrote {csv_path.relative_to(REPO_ROOT)}")
    print(f"wrote {json_path.relative_to(REPO_ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
