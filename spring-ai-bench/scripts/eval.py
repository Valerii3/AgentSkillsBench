#!/usr/bin/env python3
"""
End-to-end evaluation pipeline for spring-ai-bench.

Thin adapter on top of the shared `bench/` harness. Only Spring-AI-specific
bits live here:

  - Maven-based build sanity check and rubric `kind: maven` dispatch.
  - Sanitised root `pom.xml` (regex-rewrites the `<modules>` block to include
    only the current task).
  - Single-file submission shape: `submission/src/main/java/com/example/solution/Solution.java`.
  - Pre-written stub Solution.java so the agent has a target file to overwrite.
  - Grader workspace: fresh copy of the repo (not in-place mutation), so we
    can clean it up without touching the real repo.

Two leak fixes bundled in vs the pre-unify version:

  1. `task.meta.yaml` is NO LONGER shipped to the agent. Previously the file
     was copied into the agent workspace, leaking `source_path` (the upstream
     Spring AI test file the task was derived from) and the concepts list.
     The grader still reads it from `task_src` since it lives in the real repo.
  2. The `--spring-ai-root` flag is gone. Maven resolves the parent POM from
     the bench's own root pom.xml (via `<relativePath>../../pom.xml</relativePath>`)
     and pulls Spring AI itself from Maven Central via `<spring-ai-bom>`. The
     flag was never load-bearing for grading and made the agent container
     leak the entire upstream Spring AI source tree.

Usage:
    scripts/eval.py 01-simple-vector-store
    scripts/eval.py 01-simple-vector-store --agent codex
    scripts/eval.py all --agent claude-code --with-skill ../skills/spring-ai
    scripts/eval.py 01-simple-vector-store --skip-agent
"""
from __future__ import annotations

import re
import shutil
import subprocess
import sys
import time
from pathlib import Path

# Make `bench/` importable. spring-ai-bench/scripts/eval.py → spring-ai-bench/ → repo root.
SCRIPTS_DIR = Path(__file__).resolve().parent
BENCH_ROOT  = SCRIPTS_DIR.parent
REPO_ROOT   = BENCH_ROOT.parent
sys.path.insert(0, str(REPO_ROOT))

from bench import cli
from bench.adapter import FrameworkAdapter
from bench.docker_ops import docker_exec, log, write_run_log
from bench.workspace import ignore_dirty, workspaces_root

MAVEN_TIMEOUT_SEC = 900
WORKSPACE_PATH    = "/workspace/spring-ai-bench"

# Single-file submission. Hardcoded across all spring tasks by convention.
SUBMISSION_REL = Path("submission/src/main/java/com/example/solution/Solution.java")
SOLUTION_REL   = Path("solution/Solution.java")

SUBMISSION_STUB = (
    "package com.example.solution;\n\n"
    "public class Solution {\n"
    "    // Write your implementation here.\n"
    "}\n"
)


INSTRUCTION_TEMPLATE = """\
You are a coding agent solving one self-contained Spring AI task.

RULES:
- Do NOT ask questions, do NOT plan out loud, do NOT request clarifications.
- Read the task spec from /tmp/task.md.
- Write your Java implementation to the task folder's submission/src/main/java/com/example/solution/Solution.java.
- Do NOT modify tests, solution, rubric, pom files, or files outside this task folder's submission directory.
- Do NOT call external APIs, read API keys, or initialize provider-specific cloud models.
- Do NOT run Maven yourself; the harness will compile and grade after you stop.
- When finished, output a short (<=5 line) summary of what you wrote.
{network_hint}{skill_hint}{docs_hint}
Task is at /tmp/task.md. The task folder is {workspace_path}/tasks/{task_id}/.
Begin now.
"""


class SpringAiAdapter(FrameworkAdapter):
    name = "spring-ai"
    repo_root = BENCH_ROOT
    image_tag = "spring-ai-bench-sandbox:latest"
    dockerfile = SCRIPTS_DIR / "Dockerfile"
    docker_context = SCRIPTS_DIR
    workspace_path = WORKSPACE_PATH
    memory_limit = "5g"
    build_timeout_sec = MAVEN_TIMEOUT_SEC
    cache_mount = (Path.home() / ".spring-ai-bench-m2", "/home/dev/.m2")
    extra_blocklist_hosts = ("packages.spring.io",)
    instruction_filename_default = "instruction.md"
    rubric_kinds = frozenset({"maven"})

    # ---------- task validation ----------

    def required_task_files(self) -> tuple[str, ...]:
        return ("rubric.yaml", "pom.xml")

    # ---------- instruction template ----------

    def instruction_template(self) -> str:
        return INSTRUCTION_TEMPLATE

    # ---------- agent workspace ----------

    def populate_agent_workspace(
        self, workspace: Path, task_id: str, task_src: Path,
        instruction_filename: str,
    ) -> None:
        """Build the agent's sandbox. SHIPS ONLY:

          - root `pom.xml` (regenerated with <modules> rewritten to include
            only this task — sibling task modules removed so Maven doesn't
            try to configure them)
          - tasks/<id>/instruction.md
          - tasks/<id>/pom.xml (the task's own POM, so Maven knows what to build)
          - tasks/<id>/submission/src/main/java/.../Solution.java (empty stub)

        Notably DOES NOT ship `task.meta.yaml` — that file leaks the upstream
        source path and concepts list to the agent (leak fix #1).
        """
        # Sanitised root pom.xml: keep everything except the <modules> block,
        # which gets rewritten to point only at the current task.
        (workspace / "pom.xml").write_text(self._sanitised_root_pom(task_id))

        task_dst = workspace / "tasks" / task_id
        task_dst.mkdir(parents=True)

        instr_src = task_src / instruction_filename
        if not instr_src.exists():
            raise SystemExit(f"missing instruction variant: {instr_src}")
        shutil.copy2(instr_src, task_dst / "instruction.md")

        task_pom = task_src / "pom.xml"
        if task_pom.exists():
            shutil.copy2(task_pom, task_dst / "pom.xml")

        submission = task_dst / SUBMISSION_REL
        submission.parent.mkdir(parents=True, exist_ok=True)
        submission.write_text(SUBMISSION_STUB)

        log(f"built agent workspace: {workspace}")

    def _sanitised_root_pom(self, task_id: str) -> str:
        """Rewrite the root pom.xml's <modules> to include only the current task.

        Excludes sibling task modules so Maven doesn't try to configure them
        during the agent phase (each would otherwise try to compile or check
        the placeholder/empty Solution.java in every sibling).
        """
        text = (self.repo_root / "pom.xml").read_text()
        modules = ("    <modules>\n"
                   f"        <module>tasks/{task_id}</module>\n"
                   "    </modules>")
        return re.sub(r"\s*<modules>.*?</modules>", "\n" + modules, text, flags=re.S)

    # ---------- grader staging ----------

    def stage_grader_mount(
        self, task_id: str, agent_workspace: Path | None,
    ) -> Path:
        """Copy the agent's Solution.java back into the real repo (so reruns
        and --skip-agent keep working), then build a fresh grader workspace
        by cloning repo_root with `ignore_dirty`. Return the new workspace.

        The grader workspace is a separate copy (not the real repo) so that
        target/ and other Maven artifacts produced during grading don't
        accumulate in the real repo.
        """
        if agent_workspace is not None:
            candidate = agent_workspace / "tasks" / task_id / SUBMISSION_REL
            if candidate.exists():
                real_target = self.repo_root / "tasks" / task_id / SUBMISSION_REL
                real_target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copy2(candidate, real_target)
                log(f"persisted agent submission: "
                    f"{real_target.relative_to(self.repo_root)}")
            else:
                log(f"[warn] agent did not create {SUBMISSION_REL} in workspace")

        root = workspaces_root(self.repo_root)
        root.mkdir(exist_ok=True)
        grader = root / f"grader-{task_id}-{int(time.time())}"
        if grader.exists():
            shutil.rmtree(grader)
        shutil.copytree(self.repo_root, grader, ignore=ignore_dirty)
        return grader

    def cleanup_grader_mount(self, grader_mount: Path) -> None:
        """Delete the fresh grader workspace built in stage_grader_mount."""
        shutil.rmtree(grader_mount, ignore_errors=True)

    # ---------- build + rubric ----------

    def _mvn(self, cid: str, command: str,
             log_path: Path) -> subprocess.CompletedProcess:
        """Run a Maven command in the container, write its combined log.

        `-Psubmission` activates the submission profile (configured in the
        bench's root pom.xml to point sourceDirectory at submission/...
        instead of solution/).

        `-DtrimStackTrace=false -B` keeps stack traces full and switches off
        interactive mode for clean log output.
        """
        full = f"mvn -f pom.xml -Psubmission {command} -DtrimStackTrace=false -B"
        r = docker_exec(cid, full, self.workspace_path, timeout=MAVEN_TIMEOUT_SEC)
        write_run_log(log_path, r)
        return r

    def build_sanity_check(self, cid: str, task_id: str, log_dir: Path) -> bool:
        """Compile-only check before grading: `mvn -pl tasks/<id> test-compile`.

        If this fails, the rubric will fail too — and the rubric failures are
        setup bugs, not agent bugs. Surface this clearly.
        """
        command = f"-pl tasks/{task_id} -DskipTests test-compile"
        log(f"build sanity check: mvn {command}")
        log_path = log_dir / "build_check.log"
        r = self._mvn(cid, command, log_path)
        if r.returncode == 0:
            log("  build sanity check: OK")
            return True

        print()
        print("  ╔══════════════════════════════════════════════════════════════════╗")
        print("  ║  BUILD SANITY CHECK FAILED                                       ║")
        print("  ║  The project does not compile end-to-end. The rubric below may   ║")
        print("  ║  show failures that are setup/harness bugs, NOT agent bugs.      ║")
        print(f"  ║  Full log: {str(log_path.relative_to(self.repo_root)):<54s}║")
        print("  ╚══════════════════════════════════════════════════════════════════╝")
        from bench.rubric import print_failure_tail
        print_failure_tail("build_check", log_path,
                           r.stdout or "", r.stderr or "",
                           self.repo_root)
        return False

    def run_check(self, cid: str, task_id: str, kind: str, command: str,
                  log_path: Path) -> subprocess.CompletedProcess:
        """task_id is unused — spring rubric commands embed `-pl tasks/<id>` directly."""
        assert kind == "maven", f"SpringAiAdapter does not handle kind={kind!r}"
        return self._mvn(cid, command, log_path)

    # ---------- submission layout ----------

    def submission_root_in_repo(self, task_id: str) -> Path:
        return self.repo_root / "tasks" / task_id / SUBMISSION_REL

    def solution_root_in_repo(self, task_id: str) -> Path:
        return self.repo_root / "tasks" / task_id / SOLUTION_REL


if __name__ == "__main__":
    sys.exit(cli.main(SpringAiAdapter()))