#!/usr/bin/env python3
"""
Aggregate per-task rubric results across multiple agents into a leaderboard CSV.

Expects this layout:

    results/
      <agent-name>/
        <task-id>.rubric.json   # produced by the Gradle plugin / your eval pipeline
        summary.json            # produced by run_all.sh

Each <task-id>.rubric.json should look like:

    {
      "task": "01-payment-status",
      "checks": [
        {"id": "compiles",   "passed": true,  "points": 2},
        {"id": "tool_used",  "passed": true,  "points": 2},
        {"id": "happy_path", "passed": false, "points": 4}
      ]
    }

Usage: scripts/score.py results/ > leaderboard.csv
"""
from __future__ import annotations

import csv
import json
import sys
from pathlib import Path


def main(results_root: Path) -> int:
    agents = sorted(p.name for p in results_root.iterdir() if p.is_dir())
    if not agents:
        print(f"no agents found under {results_root}", file=sys.stderr)
        return 1

    # Discover task ids from the first agent.
    first_agent_dir = results_root / agents[0]
    task_ids = sorted(
        p.stem.replace(".rubric", "")
        for p in first_agent_dir.glob("*.rubric.json")
    )

    writer = csv.writer(sys.stdout)
    writer.writerow(["agent", *task_ids, "total", "max_total"])

    for agent in agents:
        row = [agent]
        agent_total = 0
        max_total = 0
        for task_id in task_ids:
            rubric_path = results_root / agent / f"{task_id}.rubric.json"
            if not rubric_path.exists():
                row.append("")
                continue
            data = json.loads(rubric_path.read_text())
            earned = sum(c["points"] for c in data["checks"] if c["passed"])
            total = sum(c["points"] for c in data["checks"])
            row.append(f"{earned}/{total}")
            agent_total += earned
            max_total = max(max_total, max_total + total) if False else max_total + total
        row.append(agent_total)
        row.append(max_total)
        writer.writerow(row)

    return 0


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print(__doc__, file=sys.stderr)
        sys.exit(2)
    sys.exit(main(Path(sys.argv[1])))
