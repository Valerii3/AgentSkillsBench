"""Rubric runner, result dataclasses, grades.csv writer, and snapshot logic.

The structural check kind (ripgrep pattern in submission dir) is shared
across frameworks. Build-tool-specific kinds (gradle / maven / pytest) are
dispatched through the adapter.
"""
from __future__ import annotations

import csv
import json
import os
import shlex
import shutil
import subprocess
from dataclasses import asdict, dataclass, field
from datetime import datetime, timezone
from pathlib import Path
from typing import TYPE_CHECKING, Literal

import yaml

from .agents import AgentSpec
from .docker_ops import docker_exec, log

if TYPE_CHECKING:
    from .adapter import FrameworkAdapter


Status = Literal["ok", "agent_failed", "scored_only"]
SUCCESS_STATUSES: frozenset[str] = frozenset({"ok", "scored_only"})


@dataclass
class CheckResult:
    id: str
    points: int
    passed: bool
    detail: str = ""


@dataclass
class TaskResult:
    task: str
    agent: str
    status: str                # "ok" | "agent_failed" | "scored_only"
    earned_points: int
    total_points: int
    duration_sec: float
    checks: list[CheckResult] = field(default_factory=list)


# ---------------------------------------------------------------------------
# Task-id expansion
# ---------------------------------------------------------------------------

def expand_task_ids(task_ids: list[str], bench_config_path: Path) -> list[str]:
    """Expand the literal `all` to every task id in bench.config.yaml. Preserves order
    and de-dupes."""
    if "all" not in task_ids:
        return list(dict.fromkeys(task_ids))
    if not bench_config_path.exists():
        raise SystemExit(f"`all` requested but {bench_config_path} not found")
    data = yaml.safe_load(bench_config_path.read_text()) or {}
    all_ids = [t["id"] for t in (data.get("tasks") or []) if t.get("id")]
    if not all_ids:
        raise SystemExit(f"no tasks listed in {bench_config_path}")
    # Splice all_ids in where `all` appeared, preserving any other explicit ids.
    out: list[str] = []
    for t in task_ids:
        out.extend(all_ids if t == "all" else [t])
    return list(dict.fromkeys(out))


# ---------------------------------------------------------------------------
# Results dir layout
# ---------------------------------------------------------------------------

def agent_results_dir(results_root: Path, agent_name: str,
                      run_label: str | None) -> Path:
    """Where results for this (agent, run_label) live.

    No --run-label  → results/<agent>/                (back-compat default)
    --run-label NAME → results/<agent>/<NAME>/        (segregated per config)

    Use this for log_dir, rubric.json output, snapshots, and grades.csv so
    different runs (e.g. codex with two different models) don't overwrite
    each other.
    """
    base = results_root / agent_name
    return base / run_label if run_label else base


# ---------------------------------------------------------------------------
# Rubric runner
# ---------------------------------------------------------------------------

def print_failure_tail(check_id: str, log_path: Path, stdout: str, stderr: str,
                       repo_root: Path, max_lines: int = 30) -> None:
    """Print the last N lines of a failed check's output. Prefers stderr."""
    body = stderr.strip() or stdout.strip()
    if not body:
        return
    lines = body.splitlines()
    tail = lines[-max_lines:]
    print(f"\n  ┄┄ failure: {check_id}  (full log: {log_path.relative_to(repo_root)})")
    for ln in tail:
        print(f"  │ {ln}")
    if len(lines) > max_lines:
        print(f"  ┄┄ ({len(lines) - max_lines} earlier lines suppressed)")


def run_rubric(cid: str, task_id: str, task_dir: Path, log_dir: Path,
               adapter: "FrameworkAdapter") -> list[CheckResult]:
    """Walk rubric.yaml, dispatch each check, return per-check results."""
    rubric = yaml.safe_load((task_dir / "rubric.yaml").read_text())
    results: list[CheckResult] = []

    for check in rubric["checks"]:
        cid_short = check["id"]
        kind = check["kind"]
        points = int(check["points"])
        log_path = log_dir / f"{cid_short}.log"

        if kind == "structural":
            pattern = check["grep_pattern"]
            grep_dir = check["grep_dir"]
            r = docker_exec(cid, f"rg --quiet -- {shlex.quote(pattern)} {shlex.quote(grep_dir)}",
                            adapter.workspace_path)
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail=f"pattern={pattern}",
            ))
        elif kind in adapter.rubric_kinds:
            log(f"  rubric[{cid_short}] {kind}: {check['command']}")
            r = adapter.run_check(cid, task_id, kind, check["command"], log_path)
            if r.returncode != 0:
                print_failure_tail(cid_short, log_path,
                                   r.stdout or "", r.stderr or "",
                                   adapter.repo_root)
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail="" if r.returncode == 0 else
                       f"exit={r.returncode}  ({log_path.relative_to(adapter.repo_root)})",
            ))
        else:
            results.append(CheckResult(
                id=cid_short, points=points, passed=False,
                detail=f"unsupported rubric kind: {kind}",
            ))

    return results


# ---------------------------------------------------------------------------
# Submission snapshot + grades.csv
# ---------------------------------------------------------------------------

def snapshot_submission(task_id: str, agent: str, run_label: str | None,
                        adapter: "FrameworkAdapter",
                        agent_workspace: Path | None = None) -> None:
    """Copy the agent's submission tree + a unified diff vs golden into
    results/<agent>[/<run-label>]/<task>/.

    Each adapter chooses what to snapshot (tree vs single file) by overriding
    `submission_root_in_repo`/`solution_root_in_repo`. Adapters that don't
    persist the candidate into the real repo (langgraph) override
    `snapshot_candidate_source` so we read from the agent workspace directly.
    """
    sub_root  = adapter.snapshot_candidate_source(task_id, agent_workspace)
    sol_root  = adapter.solution_root_in_repo(task_id)
    results_root = agent_results_dir(adapter.results_dir, agent, run_label)
    out_dir   = results_root / task_id / "submission"
    diff_path = results_root / task_id / "diff_vs_solution.diff"

    # Wipe any previous snapshot so we don't leave stale files mixed in.
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.parent.mkdir(parents=True, exist_ok=True)

    if sub_root.is_file():
        files = [sub_root]
        base = sub_root.parent
    else:
        files = sorted(p for p in sub_root.rglob("*")
                       if p.is_file() and p.name != ".gitkeep")
        base = sub_root

    if not files:
        print(f"  submission empty: nothing copied to {out_dir.relative_to(adapter.repo_root)}")
        return

    out_dir.mkdir(parents=True, exist_ok=True)
    total_lines = 0
    for src in files:
        rel = src.relative_to(base) if not sub_root.is_file() else src.name
        dst = out_dir / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        try:
            total_lines += sum(1 for _ in src.open("r", encoding="utf-8", errors="replace"))
        except OSError:
            pass

    print(f"  code    → {out_dir.relative_to(adapter.repo_root)}/  "
          f"({len(files)} file(s), {total_lines} lines)")

    # Diff vs golden, saved to file (no terminal spam).
    if sol_root.exists():
        try:
            r = subprocess.run(
                ["diff", "-ruN",
                 "--label", f"solution/{task_id}", "--label", f"submission/{task_id}",
                 str(sol_root), str(sub_root)],
                capture_output=True, text=True,
            )
        except FileNotFoundError:
            return  # no `diff` binary
        if r.stdout.strip():
            diff_path.write_text(r.stdout)
            n_lines = r.stdout.count("\n")
            print(f"  diff    → {diff_path.relative_to(adapter.repo_root)}  "
                  f"({n_lines} lines vs golden)")
        else:
            diff_path.write_text("# submission is identical to golden solution\n")
            print(f"  diff    → identical to golden solution")


def append_grades_csv(agent: AgentSpec, result: TaskResult, run_label: str | None,
                      adapter: "FrameworkAdapter") -> None:
    """Append one row per run to results/<agent>[/<run-label>]/_reports/grades.csv."""
    reports_dir = agent_results_dir(adapter.results_dir, agent.name, run_label) / "_reports"
    reports_dir.mkdir(parents=True, exist_ok=True)
    csv_path = reports_dir / "grades.csv"

    earned = result.earned_points
    total  = result.total_points
    pct    = round(100.0 * earned / total, 1) if total else 0.0

    check_map = {c.id: ("1" if c.passed else "0") for c in result.checks}

    small_model = next(
        (os.environ[k] for k in agent.small_model_envs if os.environ.get(k)),
        "",
    )

    base_fields = [
        "timestamp_utc", "agent", "task", "status",
        "earned", "total", "percent", "duration_sec",
        "model", "small_model",
    ]
    check_fields = [f"check.{k}" for k in sorted(check_map)]
    new_row = {
        "timestamp_utc": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "agent": agent.name,
        "task": result.task,
        "status": result.status,
        "earned": earned,
        "total": total,
        "percent": pct,
        "duration_sec": result.duration_sec,
        "model": os.environ.get(agent.model_env, ""),
        "small_model": small_model,
        **{f"check.{k}": v for k, v in check_map.items()},
    }

    # Read existing rows so we can grow the column set when a new check appears.
    existing_rows: list[dict] = []
    existing_fields: list[str] = []
    if csv_path.exists():
        with csv_path.open("r", newline="", encoding="utf-8") as f:
            reader = csv.DictReader(f)
            existing_fields = list(reader.fieldnames or [])
            existing_rows = list(reader)

    all_fields = list(dict.fromkeys(existing_fields + base_fields + check_fields))
    with csv_path.open("w", newline="", encoding="utf-8") as f:
        writer = csv.DictWriter(f, fieldnames=all_fields)
        writer.writeheader()
        for row in existing_rows:
            writer.writerow({k: row.get(k, "") for k in all_fields})
        writer.writerow({k: new_row.get(k, "") for k in all_fields})

    print(f"  grades  → {csv_path.relative_to(adapter.repo_root)}  "
          f"(appended row {len(existing_rows)+1})")


def write_rubric_json(result: TaskResult, run_label: str | None,
                      adapter: "FrameworkAdapter") -> Path:
    """Emit the per-task rubric.json snapshot."""
    results_root = agent_results_dir(adapter.results_dir, result.agent, run_label)
    out_json = results_root / f"{result.task}.rubric.json"
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(asdict(result), indent=2))
    return out_json