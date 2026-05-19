#!/usr/bin/env python3
"""Aggregate per-task rubric JSON files into a leaderboard CSV."""

from __future__ import annotations

import csv
import json
import sys
from pathlib import Path


def find_run_dirs(results_root: Path) -> list[Path]:
    seen: set[Path] = set()
    for rubric in results_root.rglob("*.rubric.json"):
        seen.add(rubric.parent)
    return sorted(seen, key=lambda path: path.relative_to(results_root).as_posix())


def main(results_root: Path) -> int:
    if not results_root.is_dir():
        print(f"not a directory: {results_root}", file=sys.stderr)
        return 2

    run_dirs = find_run_dirs(results_root)
    if not run_dirs:
        print(f"no *.rubric.json files found under {results_root}", file=sys.stderr)
        return 1

    task_ids: set[str] = set()
    for run_dir in run_dirs:
        for rubric in run_dir.glob("*.rubric.json"):
            task_ids.add(rubric.stem.replace(".rubric", ""))
    tasks = sorted(task_ids)

    writer = csv.writer(sys.stdout)
    writer.writerow(["run", "earned", "total", "percent", *tasks])

    for run_dir in run_dirs:
        earned_total = 0
        max_total = 0
        task_scores: dict[str, str] = {}
        for task_id in tasks:
            rubric_path = run_dir / f"{task_id}.rubric.json"
            if not rubric_path.exists():
                task_scores[task_id] = ""
                continue
            try:
                data = json.loads(rubric_path.read_text())
            except json.JSONDecodeError as exc:
                print(f"warn: skipping malformed {rubric_path}: {exc}", file=sys.stderr)
                task_scores[task_id] = "ERR"
                continue
            earned = int(data.get("earned_points", 0))
            total = int(data.get("total_points", 0))
            earned_total += earned
            max_total += total
            task_scores[task_id] = f"{earned}/{total}"

        percent = round(100.0 * earned_total / max_total, 1) if max_total else 0.0
        writer.writerow([
            run_dir.relative_to(results_root).as_posix(),
            earned_total,
            max_total,
            percent,
            *[task_scores[task_id] for task_id in tasks],
        ])
    return 0


if __name__ == "__main__":
    root = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("results")
    raise SystemExit(main(root))
