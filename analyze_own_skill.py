#!/usr/bin/env python3
"""
Analyze koog-bench own-skill runs:
  - Score (sum of rubric earned/total)
  - Uncached input + output tokens (Codex: input - cached + output)
  - SKILL.md reads, reference/*.md reads
  - docs.koog.ai / api.koog.ai page fetches
  - koog-gen CLI invocations
  - First-event ordering per task (which of: skill, reference, docs, cli)

Usage:  ./analyze_own_skill.py <run_dir1> [<run_dir2> ...]
"""
import json
import re
import sys
from collections import Counter, defaultdict
from pathlib import Path


SKILL_FILE_RE = re.compile(r"/home/dev/\.agents/skills/koog/SKILL\.md")
SKILL_REF_RE  = re.compile(r"/home/dev/\.agents/skills/koog/references/([a-zA-Z0-9_-]+\.md)")
DOCS_URL_RE   = re.compile(r"docs\.koog\.ai/([A-Za-z0-9_./-]*)")
API_URL_RE    = re.compile(r"api\.koog\.ai/([A-Za-z0-9_./-]*)")
KOOG_GEN_RE   = re.compile(r"\bkoog-gen(?:[^a-zA-Z0-9_]|$)")
EXCLUDE_TASK  = {"00-demo"}


def task_transcript(task_dir: Path) -> Path | None:
    cx = task_dir / "codex_thinking"
    if not cx.is_dir():
        return None
    cands = sorted(cx.glob("*.jsonl"))
    return cands[-1] if cands else None


def parse_rubric(rubric: Path) -> tuple[int, int]:
    d = json.loads(rubric.read_text())
    return d.get("earned_points", 0), d.get("total_points", 0)


def parse_transcript(jl: Path):
    """Return list of (timestamp, kind, detail) events, and final token usage dict."""
    events = []
    last_usage = None
    for line in jl.open():
        try:
            obj = json.loads(line)
        except json.JSONDecodeError:
            continue
        if not isinstance(obj, dict):
            continue
        ts = obj.get("timestamp", "")
        payload = obj.get("payload") if isinstance(obj.get("payload"), dict) else {}

        # token totals
        if payload.get("type") == "token_count":
            info = payload.get("info", {})
            tot = info.get("total_token_usage")
            if isinstance(tot, dict):
                last_usage = tot

        # shell commands and tool calls
        if payload.get("type") in ("function_call", "custom_tool_call"):
            args = payload.get("arguments", "")
            cmd = ""
            if isinstance(args, str):
                try:
                    a = json.loads(args)
                    cmd = a.get("cmd", "") if isinstance(a, dict) else ""
                except json.JSONDecodeError:
                    cmd = args
            # Also include the URL field if present
            blob = cmd

            if SKILL_FILE_RE.search(blob):
                events.append((ts, "skill_md", "SKILL.md"))
            for m in SKILL_REF_RE.finditer(blob):
                events.append((ts, "reference", m.group(1)))
            for m in DOCS_URL_RE.finditer(blob):
                events.append((ts, "docs", "docs.koog.ai/" + m.group(1)))
            for m in API_URL_RE.finditer(blob):
                events.append((ts, "docs", "api.koog.ai/" + m.group(1)))
            if KOOG_GEN_RE.search(blob):
                events.append((ts, "koog_gen", blob[:80]))

    return events, last_usage


def analyze_run(run_dir: Path):
    task_dirs = sorted(
        p for p in run_dir.iterdir()
        if p.is_dir() and (p / "codex_thinking").is_dir() and p.name not in EXCLUDE_TASK
    )

    total_earned = 0
    total_total = 0
    total_uncached = 0
    total_output = 0

    per_kind = Counter()
    per_ref_file = Counter()
    per_docs_page = Counter()
    first_event_per_task = Counter()  # task -> first kind seen
    koog_gen_first_pos = []           # position of first koog-gen call vs. first skill/docs read

    per_task_first_order = {}

    for td in task_dirs:
        rubric = run_dir / f"{td.name}.rubric.json"
        if rubric.exists():
            e, t = parse_rubric(rubric)
            total_earned += e
            total_total += t

        jl = task_transcript(td)
        if jl is None:
            continue

        events, usage = parse_transcript(jl)
        if usage:
            total_uncached += usage.get("input_tokens", 0) - usage.get("cached_input_tokens", 0)
            total_output += usage.get("output_tokens", 0)

        # tally
        seen_first = None
        first_skill_or_docs_idx = None
        first_kg_idx = None
        for i, (ts, kind, detail) in enumerate(events):
            per_kind[kind] += 1
            if kind == "reference":
                per_ref_file[detail] += 1
            if kind == "docs":
                per_docs_page[detail] += 1
            if seen_first is None and kind in ("skill_md", "reference", "docs", "koog_gen"):
                seen_first = kind
            if first_skill_or_docs_idx is None and kind in ("skill_md", "reference", "docs"):
                first_skill_or_docs_idx = i
            if first_kg_idx is None and kind == "koog_gen":
                first_kg_idx = i
        if seen_first:
            first_event_per_task[seen_first] += 1
            per_task_first_order[td.name] = seen_first
        if first_kg_idx is not None and first_skill_or_docs_idx is not None:
            koog_gen_first_pos.append(("after" if first_kg_idx > first_skill_or_docs_idx else "before",
                                       td.name))
        elif first_kg_idx is not None:
            koog_gen_first_pos.append(("only", td.name))

    return {
        "run": run_dir.name,
        "tasks": len(task_dirs),
        "earned": total_earned,
        "total": total_total,
        "pct": (100.0 * total_earned / total_total) if total_total else 0.0,
        "uncached": total_uncached,
        "output": total_output,
        "uncached_plus_output": total_uncached + total_output,
        "skill_md_reads": per_kind["skill_md"],
        "reference_reads": per_kind["reference"],
        "distinct_refs": dict(per_ref_file),
        "docs_reads": per_kind["docs"],
        "distinct_docs": len(per_docs_page),
        "top_docs": per_docs_page.most_common(8),
        "koog_gen_calls": per_kind["koog_gen"],
        "first_event_per_task": dict(first_event_per_task),
        "per_task_first": per_task_first_order,
        "koog_gen_ordering": Counter(o for o, _ in koog_gen_first_pos),
        "koog_gen_tasks": [t for _, t in koog_gen_first_pos],
    }


def fmt_int(n):
    return f"{n:,}"


def print_run(r):
    print()
    print("=" * 72)
    print(f"RUN: {r['run']}")
    print("=" * 72)
    print(f"  tasks                : {r['tasks']}")
    print(f"  score                : {r['earned']}/{r['total']}  ({r['pct']:.2f}%)")
    print(f"  uncached input       : {fmt_int(r['uncached'])}")
    print(f"  output               : {fmt_int(r['output'])}")
    print(f"  uncached + output    : {fmt_int(r['uncached_plus_output'])}")
    n = max(r["tasks"], 1)
    print(f"  per-task u+o         : {fmt_int(r['uncached_plus_output'] // n)}")
    print()
    print(f"  SKILL.md reads       : {r['skill_md_reads']}")
    print(f"  reference reads      : {r['reference_reads']}  across {len(r['distinct_refs'])} distinct files")
    for fname, cnt in sorted(r['distinct_refs'].items(), key=lambda x: -x[1]):
        print(f"      {fname:<28s} {cnt}")
    print(f"  docs/API page reads  : {r['docs_reads']}  ({r['distinct_docs']} distinct URLs)")
    for url, cnt in r["top_docs"]:
        print(f"      {url[:60]:<60s} {cnt}")
    print(f"  koog-gen calls       : {r['koog_gen_calls']}  (in {len(r['koog_gen_tasks'])} tasks)")
    if r['koog_gen_calls']:
        for t in r['koog_gen_tasks']:
            print(f"      task: {t}")
        print(f"      ordering vs first skill/docs read: {dict(r['koog_gen_ordering'])}")
    print()
    print(f"  first-event-per-task breakdown:")
    for k, v in sorted(r['first_event_per_task'].items(), key=lambda x: -x[1]):
        print(f"      {k:<12s} {v}/{r['tasks']}")


def main():
    if len(sys.argv) < 2:
        print("usage: analyze_own_skill.py <run_dir1> [run_dir2 ...]", file=sys.stderr)
        sys.exit(1)
    for run_dir in sys.argv[1:]:
        try:
            r = analyze_run(Path(run_dir))
            print_run(r)
        except Exception as e:
            print(f"FAILED for {run_dir}: {e}", file=sys.stderr)


if __name__ == "__main__":
    main()