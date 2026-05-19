#!/usr/bin/env python3
"""
End-to-end evaluation pipeline for langgraph-bench.

Thin adapter on top of the shared `bench/` harness. Only LangGraph-specific
bits live here:

  - pytest-based grading (`pytest tests/test_task.py::test_xyz -q`)
  - pip-installed per-task dependencies (requirements.txt)
  - single-file submission shape (solution.py at the task root, NOT in a
    submission/ subfolder like the original)
  - Python pip cache (~/.langgraph-bench-pip-cache)

One leak fix bundled in: `task.meta.yaml` is no longer shipped to the agent
(it leaks `seed_path` — the upstream LangGraph tutorial file each task was
derived from — and the concepts list). Same fix as spring's.

Convention notes:

  - The golden solution lives at `tasks/<id>/solution.py` and is never
    modified by an agent run.
  - The candidate is persisted to `tasks/<id>/submission/solution.py` (a
    new subdirectory) after each agent run. This is the file --skip-agent
    re-scores on subsequent invocations.
  - During grading, the candidate is overlaid onto solution.py in a fresh
    grader workspace so the existing `import solution` in tests/test_task.py
    keeps working unchanged.

Usage:
    scripts/eval.py 01-basic-chatbot
    scripts/eval.py all --agent claude-code --with-skill ../skills/langgraph-fundamentals
    scripts/eval.py 02-add-tools --skip-agent
"""
from __future__ import annotations

import shutil
import subprocess
import sys
import time
from pathlib import Path

# Make `bench/` importable. langgraph-bench/scripts/eval.py → langgraph-bench/ → repo root.
SCRIPTS_DIR = Path(__file__).resolve().parent
BENCH_ROOT  = SCRIPTS_DIR.parent
REPO_ROOT   = BENCH_ROOT.parent
sys.path.insert(0, str(REPO_ROOT))

from bench import cli
from bench.adapter import FrameworkAdapter
from bench.docker_ops import docker_exec, log, write_run_log
from bench.workspace import ignore_dirty, workspaces_root

PYTEST_TIMEOUT_SEC = 300
WORKSPACE_PATH     = "/workspace/langgraph-bench"

SUBMISSION_REL = Path("submission/solution.py")
SOLUTION_REL   = Path("solution.py")

SUBMISSION_STUB = "# Write your implementation here.\n"


INSTRUCTION_TEMPLATE = """\
You are a coding agent solving one self-contained LangGraph task.

RULES:
- Do NOT ask questions, do NOT plan out loud, do NOT request clarifications.
- Read the task spec from /tmp/task.md.
- Write your Python implementation in the task folder's solution.py file.
- Do NOT modify tests, requirements, rubric, or files outside this task folder.
- Do NOT call external APIs, read API keys, or initialize cloud models.
- Do NOT run pytest yourself; the harness will install dependencies and grade after you stop.
- When finished, output a short (<=5 line) summary of what you wrote.
{network_hint}{skill_hint}{docs_hint}
Task is at /tmp/task.md. The task folder is {workspace_path}/tasks/{task_id}/.
Begin now.
"""


class LangGraphAdapter(FrameworkAdapter):
    name = "langgraph"
    repo_root = BENCH_ROOT
    image_tag = "langgraph-bench-sandbox:latest"
    dockerfile = SCRIPTS_DIR / "Dockerfile"
    docker_context = SCRIPTS_DIR
    workspace_path = WORKSPACE_PATH
    memory_limit = "4g"
    build_timeout_sec = PYTEST_TIMEOUT_SEC
    cache_mount = (Path.home() / ".langgraph-bench-pip-cache",
                   "/home/dev/.cache/pip")
    extra_blocklist_hosts = ("pypi.org", "files.pythonhosted.org")
    instruction_filename_default = "instruction.md"
    rubric_kinds = frozenset({"pytest"})

    # ---------- task validation ----------

    def required_task_files(self) -> tuple[str, ...]:
        return ("rubric.yaml", "requirements.txt")

    # ---------- instruction template ----------

    def instruction_template(self) -> str:
        return INSTRUCTION_TEMPLATE

    # ---------- agent workspace ----------

    def populate_agent_workspace(
        self, workspace: Path, task_id: str, task_src: Path,
        instruction_filename: str,
    ) -> None:
        """Ship a minimal task tree to the agent. SHIPS ONLY:

          - tasks/<id>/instruction.md
          - tasks/<id>/requirements.txt (so the agent knows which langgraph
            version + helper packages are pinned)
          - tasks/<id>/solution.py (empty stub for the agent to overwrite)

        Notably DOES NOT ship `task.meta.yaml` (leak fix) — it contains
        `seed_path` (the upstream LangGraph tutorial each task was derived
        from) and a concepts list. Also DOES NOT ship `tests/` or `rubric.yaml`.
        """
        task_dst = workspace / "tasks" / task_id
        task_dst.mkdir(parents=True)

        instr_src = task_src / instruction_filename
        if not instr_src.exists():
            raise SystemExit(f"missing instruction variant: {instr_src}")
        shutil.copy2(instr_src, task_dst / "instruction.md")

        reqs = task_src / "requirements.txt"
        if reqs.exists():
            shutil.copy2(reqs, task_dst / "requirements.txt")

        (task_dst / "solution.py").write_text(SUBMISSION_STUB)
        log(f"built agent workspace: {workspace}")

    # ---------- grader staging ----------

    def stage_grader_mount(
        self, task_id: str, agent_workspace: Path | None,
    ) -> Path:
        """Persist the candidate to `tasks/<id>/submission/solution.py`, then
        build a fresh grader workspace by copying the task directory and
        overlaying the candidate onto `solution.py`.

        Note: the golden `tasks/<id>/solution.py` is NEVER modified by this
        adapter. The grader workspace's `solution.py` is the candidate (or
        the golden, if --skip-agent is used and no prior submission exists).
        """
        # 1. Persist the agent's solution.py from the workspace into the repo
        #    at tasks/<id>/submission/solution.py so subsequent --skip-agent
        #    runs can re-score it without rerunning the agent.
        if agent_workspace is not None:
            candidate = agent_workspace / "tasks" / task_id / "solution.py"
            if candidate.exists():
                persistent = self.repo_root / "tasks" / task_id / SUBMISSION_REL
                persistent.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(candidate, persistent)
                log(f"persisted agent submission: "
                    f"{persistent.relative_to(self.repo_root)}")
            else:
                log(f"[warn] agent did not create solution.py in workspace")

        # 2. Build a fresh grader workspace with the candidate overlaid on
        #    solution.py (so `import solution` in tests still works).
        root = workspaces_root(self.repo_root)
        root.mkdir(exist_ok=True)
        grader = root / f"grader-{task_id}-{int(time.time())}"
        if grader.exists():
            shutil.rmtree(grader)
        grader.mkdir(parents=True)

        task_dst = grader / "tasks" / task_id
        shutil.copytree(self.repo_root / "tasks" / task_id, task_dst,
                        ignore=ignore_dirty)

        # Overlay: if a persisted candidate exists, copy it on top of the
        # workspace's solution.py. Without this, --skip-agent on a task that
        # never had an agent run scores the golden — that quirk is
        # documented but rare in practice.
        candidate_in_repo = self.repo_root / "tasks" / task_id / SUBMISSION_REL
        if candidate_in_repo.exists():
            shutil.copy2(candidate_in_repo, task_dst / "solution.py")

        return grader

    def cleanup_grader_mount(self, grader_mount: Path) -> None:
        shutil.rmtree(grader_mount, ignore_errors=True)

    # ---------- build + rubric ----------

    def prepare_grader_env(self, cid: str, task_id: str,
                           log_dir: Path) -> bool:
        """Install the task's requirements.txt before pytest can collect tests."""
        log_path = log_dir / "pip_install.log"
        cmd = f"cd tasks/{task_id} && python -m pip install --user -r requirements.txt"
        log(f"installing requirements for {task_id}")
        r = docker_exec(cid, cmd, self.workspace_path, timeout=PYTEST_TIMEOUT_SEC)
        write_run_log(log_path, r)
        if r.returncode != 0:
            from bench.rubric import print_failure_tail
            print_failure_tail("pip_install", log_path,
                               r.stdout or "", r.stderr or "",
                               self.repo_root)
            return False
        return True

    def build_sanity_check(self, cid: str, task_id: str, log_dir: Path) -> bool:
        """pytest --collect-only verifies the test file can import the
        candidate's solution.py (i.e. it's syntactically valid and exports
        whatever the test imports)."""
        log_path = log_dir / "build_check.log"
        cmd = f"cd tasks/{task_id} && python -m pytest tests/test_task.py --collect-only -q"
        log("build sanity check: pytest --collect-only")
        r = docker_exec(cid, cmd, self.workspace_path, timeout=PYTEST_TIMEOUT_SEC)
        write_run_log(log_path, r)
        if r.returncode == 0:
            log("  build sanity check: OK")
            return True

        print()
        print("  ╔══════════════════════════════════════════════════════════════════╗")
        print("  ║  BUILD SANITY CHECK FAILED                                       ║")
        print("  ║  pytest could not collect the test file. The rubric will likely  ║")
        print("  ║  fail for the same reason (probably a syntax error in solution). ║")
        print(f"  ║  Full log: {str(log_path.relative_to(self.repo_root)):<54s}║")
        print("  ╚══════════════════════════════════════════════════════════════════╝")
        from bench.rubric import print_failure_tail
        print_failure_tail("build_check", log_path,
                           r.stdout or "", r.stderr or "",
                           self.repo_root)
        return False

    def run_check(self, cid: str, task_id: str, kind: str, command: str,
                  log_path: Path) -> subprocess.CompletedProcess:
        """pytest commands are relative — prefix with `cd tasks/<id>` so the
        candidate's `solution.py` is on the import path."""
        assert kind == "pytest", f"LangGraphAdapter does not handle kind={kind!r}"
        full = f"cd tasks/{task_id} && {command}"
        r = docker_exec(cid, full, self.workspace_path, timeout=PYTEST_TIMEOUT_SEC)
        write_run_log(log_path, r)
        return r

    # ---------- submission layout ----------

    def submission_root_in_repo(self, task_id: str) -> Path:
        """`tasks/<id>/submission/solution.py` — the persistent candidate.
        File may not exist yet if the agent has never been run for this task."""
        return self.repo_root / "tasks" / task_id / SUBMISSION_REL

    def solution_root_in_repo(self, task_id: str) -> Path:
        """`tasks/<id>/solution.py` — the golden reference."""
        return self.repo_root / "tasks" / task_id / SOLUTION_REL


if __name__ == "__main__":
    sys.exit(cli.main(LangGraphAdapter()))