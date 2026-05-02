#!/usr/bin/env python3
"""
Run goldenTest for one or all tasks in the docker sandbox.

Verifies that each task's hidden golden solution passes its own behavioral tests.
No agent, no API calls, no rubric, no submission copying — pure harness sanity check.

Usage:
    scripts/check_golden.py                # all tasks
    scripts/check_golden.py 00-demo        # one task
    scripts/check_golden.py 00-demo 03-tone  # several
"""
from __future__ import annotations

import argparse
import subprocess
import sys
import time
from pathlib import Path

import yaml

REPO_ROOT      = Path(__file__).resolve().parent.parent
DOCKER_IMAGE   = "koog-bench-sandbox:latest"
WORKSPACE_PATH = "/workspace/koog-bench"
LOG_DIR        = REPO_ROOT / "results" / "_golden_check"


def all_task_ids() -> list[str]:
    cfg = yaml.safe_load((REPO_ROOT / "bench.config.yaml").read_text())
    return [t["id"] for t in cfg["tasks"]]


def run_golden(task_ids: list[str]) -> dict[str, bool]:
    LOG_DIR.mkdir(parents=True, exist_ok=True)
    gradle_cache = Path.home() / ".koog-bench-gradle-cache"
    gradle_cache.mkdir(exist_ok=True)

    # Single container shared across all tasks — saves ~5s/task in startup.
    name = f"koog-bench-golden-{int(time.time())}"
    print(f"[golden] starting container {name}")
    cid = subprocess.run(
        ["docker", "run", "-d", "--rm", "--name", name,
         "-v", f"{REPO_ROOT}:{WORKSPACE_PATH}",
         "-v", f"{gradle_cache}:/home/dev/.gradle",
         "-w", WORKSPACE_PATH, "--cpus", "2", "--memory", "4g",
         DOCKER_IMAGE, "sleep", "infinity"],
        check=True, capture_output=True, text=True,
    ).stdout.strip()

    results: dict[str, bool] = {}
    try:
        for tid in task_ids:
            target = f":tasks:{tid}:goldenTest"
            print(f"\n[golden] {target}")
            log_path = LOG_DIR / f"{tid}.log"
            r = subprocess.run(
                ["docker", "exec", "-u", "dev", "-w", WORKSPACE_PATH, cid,
                 "bash", "-lc", f"gradle {target} --console=plain --no-daemon"],
                capture_output=True, text=True, timeout=600,
            )
            log_path.write_text((r.stdout or "") + "\n--- stderr ---\n" + (r.stderr or ""))
            ok = r.returncode == 0
            results[tid] = ok
            mark = "OK  " if ok else "FAIL"
            print(f"[golden] [{mark}] {tid}    log: {log_path.relative_to(REPO_ROOT)}")
            if not ok:
                tail = (r.stderr or r.stdout or "").splitlines()[-15:]
                for ln in tail:
                    print(f"  │ {ln}")
    finally:
        subprocess.run(["docker", "stop", cid], capture_output=True, timeout=30)

    return results


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("task_ids", nargs="*",
                    help="task ids to check; default = all in bench.config.yaml")
    args = ap.parse_args()

    task_ids = args.task_ids or all_task_ids()
    print(f"[golden] checking {len(task_ids)} task(s): {', '.join(task_ids)}")

    started = time.time()
    results = run_golden(task_ids)

    print(f"\n=== goldenTest summary ({round(time.time()-started, 1)}s) ===")
    width = max(len(t) for t in results)
    for tid, ok in results.items():
        mark = "OK  " if ok else "FAIL"
        print(f"  [{mark}] {tid:<{width}}")
    n_ok = sum(1 for ok in results.values() if ok)
    print(f"  {n_ok}/{len(results)} passing")
    return 0 if n_ok == len(results) else 1


if __name__ == "__main__":
    sys.exit(main())
