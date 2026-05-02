#!/usr/bin/env python3
"""
Aggregate per-task rubric results across multiple agent runs into a leaderboard CSV.

Discovers any directory under `results/` that contains `*.rubric.json` files,
so it works for both the default layout and `--run-label`-segregated layouts:

    results/
      claude-code/
        00-demo.rubric.json
        01-payment-status.rubric.json
      codex/
        00-demo.rubric.json
        01-payment-status.rubric.json
      codex/gpt-5.4mini/                 # a run-label produced by `eval.py --run-label gpt-5.4mini`
        00-demo.rubric.json
        ...

Each rubric.json should look like:

    {
      "task": "01-payment-status",
      "checks": [
        {"id": "compiles",   "passed": true,  "points": 2},
        {"id": "tool_used",  "passed": true,  "points": 2},
        {"id": "happy_path", "passed": false, "points": 4}
      ]
    }

The leaderboard row label is the directory's path relative to `results/` (e.g.
`codex` or `codex/gpt-5.4mini`), so different configurations of the same agent
appear as separate rows.

Usage: scripts/score.py results/ > leaderboard.csv
"""
from __future__ import annotations

import csv
import json
import sys
from pathlib import Path


def find_run_dirs(results_root: Path) -> list[Path]:
    """Return every dir under results_root that holds at least one *.rubric.json."""
    seen: set[Path] = set()
    for rubric in results_root.rglob("*.rubric.json"):
        seen.add(rubric.parent)
    return sorted(seen, key=lambda p: p.relative_to(results_root).as_posix())


def main(results_root: Path) -> int:
    if not results_root.is_dir():
        print(f"not a directory: {results_root}", file=sys.stderr)
        return 1

    run_dirs = find_run_dirs(results_root)
    if not run_dirs:
        print(f"no *.rubric.json files found under {results_root}", file=sys.stderr)
        return 1

    # Union of every task id observed in any run, sorted for stable column order.
    task_ids: set[str] = set()
    for d in run_dirs:
        for r in d.glob("*.rubric.json"):
            task_ids.add(r.stem.replace(".rubric", ""))
    sorted_task_ids = sorted(task_ids)

    writer = csv.writer(sys.stdout)
    writer.writerow(["run", *sorted_task_ids, "total", "max_total"])

    for d in run_dirs:
        run_label = d.relative_to(results_root).as_posix()
        row = [run_label]
        agent_total = 0
        max_total = 0
        for task_id in sorted_task_ids:
            rubric_path = d / f"{task_id}.rubric.json"
            if not rubric_path.exists():
                row.append("")
                continue
            try:
                data = json.loads(rubric_path.read_text())
            except json.JSONDecodeError as e:
                print(f"warn: skipping malformed {rubric_path}: {e}", file=sys.stderr)
                row.append("")
                continue
            checks = data.get("checks", [])
            earned = sum(c["points"] for c in checks if c.get("passed"))
            total = sum(c["points"] for c in checks)
            row.append(f"{earned}/{total}")
            agent_total += earned
            max_total += total
        row.append(agent_total)
        row.append(max_total)
        writer.writerow(row)

    return 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    sys.exit(main(Path(sys.argv[1])))
