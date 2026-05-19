#!/usr/bin/env python3
"""
Total score for a benchmark run.

Walks <run_dir>/*.rubric.json, sums earned_points and total_points.

Usage:
    ./score.py <run_dir> [--include-demo]
"""
import json
import sys
from pathlib import Path


def main():
    args = sys.argv[1:]
    if not args:
        print("usage: score.py <run_dir> [--include-demo]", file=sys.stderr)
        sys.exit(1)

    run_dir = Path(args[0])
    include_demo = "--include-demo" in args[1:]

    rubrics = sorted(run_dir.glob("*.rubric.json"))
    if not rubrics:
        print(f"no *.rubric.json under {run_dir}", file=sys.stderr)
        sys.exit(1)

    earned_sum = 0
    total_sum = 0
    rows = []

    for r in rubrics:
        data = json.loads(r.read_text())
        task = data.get("task", r.stem.replace(".rubric", ""))
        if task == "00-demo" and not include_demo:
            continue
        earned = data.get("earned_points", 0)
        total = data.get("total_points", 0)
        earned_sum += earned
        total_sum += total
        rows.append((task, earned, total))

    width = max(len(t) for t, _, _ in rows)
    for task, e, t in rows:
        print(f"  {task:<{width}}  {e:>3}/{t:<3}")
    pct = (100.0 * earned_sum / total_sum) if total_sum else 0.0
    print(f"\ntasks={len(rows)}  score={earned_sum}/{total_sum}  pct={pct:.2f}%")


if __name__ == "__main__":
    main()
