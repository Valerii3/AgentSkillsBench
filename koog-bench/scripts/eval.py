#!/usr/bin/env python3
"""
End-to-end evaluation pipeline for koog-bench.

This file is a thin adapter on top of the shared `bench/` harness. All
orchestration (two-phase Docker, three-channel skill injection, rubric
runner, grades.csv, status polling) lives in `bench.*`. This module only
implements the Koog-specific bits:

  - Gradle-based build sanity check (`compileSubmissionTestKotlin`)
  - rubric `kind: gradle` dispatch
  - Sanitised settings.gradle.kts regeneration in the agent workspace
  - Copy submission back into the real repo before grading

Usage:
    scripts/eval.py 00-demo                          # one task
    scripts/eval.py 00-demo 01-payment-status        # several tasks
    scripts/eval.py all --agent codex                # every task in bench.config.yaml
    scripts/eval.py 00-demo --agent claude-code --keep-container
    scripts/eval.py 00-demo --skip-agent             # only score whatever is already in submission/

A failure in one task doesn't abort the sweep — the next task still runs.
"""
from __future__ import annotations

import shutil
import subprocess
import sys
from pathlib import Path

# Make `bench/` importable. koog-bench/scripts/eval.py → koog-bench/ → repo root.
SCRIPTS_DIR = Path(__file__).resolve().parent
BENCH_ROOT  = SCRIPTS_DIR.parent
REPO_ROOT   = BENCH_ROOT.parent
sys.path.insert(0, str(REPO_ROOT))

from bench import cli
from bench.adapter import FrameworkAdapter
from bench.docker_ops import docker_exec, log, write_run_log
from bench.workspace import ignore_dirty

GRADLE_TIMEOUT_SEC = 600
WORKSPACE_PATH     = "/workspace/koog-bench"


SETTINGS_TEMPLATE = '''rootProject.name = "koog-bench"

pluginManagement {{
    repositories {{
        gradlePluginPortal()
        mavenCentral()
    }}
}}

dependencyResolutionManagement {{
    repositoriesMode.set(RepositoriesMode.PREFER_SETTINGS)
    repositories {{
        mavenCentral()
        maven("https://packages.jetbrains.team/maven/p/grazi/grazie-platform-public")
    }}
}}

include(":harness")
include(":tasks:{task_id}")
project(":tasks:{task_id}").projectDir = file("tasks/{task_id}")
'''


INSTRUCTION_TEMPLATE = """\
You are a coding agent solving a single self-contained task.

RULES:
- Do NOT ask questions, do NOT plan out loud, do NOT request clarifications.
- Read the task spec from /tmp/task.md.
- Write your Kotlin source files into the existing `submission/src/main/kotlin/...` directory under the task folder.
- Do NOT modify any file outside `tasks/<task-id>/submission/`.
- Do NOT run gradle yourself; the harness will compile and grade after you stop.
- When finished, output a short (<=5 line) summary of what you wrote.
{network_hint}{skill_hint}{docs_hint}
Task is at /tmp/task.md. The task folder is {workspace_path}/tasks/{task_id}/.
Begin now.
"""


class KoogAdapter(FrameworkAdapter):
    name = "koog"
    repo_root = BENCH_ROOT
    image_tag = "koog-bench-sandbox:latest"
    dockerfile = SCRIPTS_DIR / "Dockerfile"
    docker_context = SCRIPTS_DIR
    workspace_path = WORKSPACE_PATH
    memory_limit = "4g"
    build_timeout_sec = GRADLE_TIMEOUT_SEC
    cache_mount = (Path.home() / ".koog-bench-gradle-cache",
                   "/home/dev/.gradle")
    extra_blocklist_hosts = ("packages.jetbrains.team",)
    instruction_filename_default = "instruction.md"
    rubric_kinds = frozenset({"gradle"})

    # ---------- task validation ----------

    def required_task_files(self) -> tuple[str, ...]:
        return ("rubric.yaml",)

    # ---------- instruction template ----------

    def instruction_template(self) -> str:
        return INSTRUCTION_TEMPLATE

    # ---------- agent workspace ----------

    def populate_agent_workspace(
        self, workspace: Path, task_id: str, task_src: Path,
        instruction_filename: str,
    ) -> None:
        """Build a sandboxed workspace containing only the bits the agent
        legitimately needs to solve `task_id`.

        Excluded so they can't leak grading signal:
          - sibling tasks/ folders (their instructions and prior submissions)
          - the current task's tests/ and solution/
          - any pre-existing build/, .gradle/, .kotlin/ artifacts
          - eval scripts, results/, project meta-docs

        settings.gradle.kts is regenerated to include only the current task
        and :harness so Gradle configures cleanly.
        """
        # Sanitised settings.gradle.kts + root build files copied verbatim.
        (workspace / "settings.gradle.kts").write_text(
            SETTINGS_TEMPLATE.format(task_id=task_id)
        )
        shutil.copy2(self.repo_root / "build.gradle.kts",
                     workspace / "build.gradle.kts")
        if (self.repo_root / "gradle.properties").exists():
            shutil.copy2(self.repo_root / "gradle.properties",
                         workspace / "gradle.properties")

        # buildSrc + harness, minus any dirty build artifacts.
        shutil.copytree(self.repo_root / "buildSrc",
                        workspace / "buildSrc", ignore=ignore_dirty)
        shutil.copytree(self.repo_root / "harness",
                        workspace / "harness", ignore=ignore_dirty)

        # Only the current task. Instruction (chosen variant) + task
        # build.gradle.kts only — no tests/, no solution/, no submissions
        # from sibling tasks.
        task_dst = workspace / "tasks" / task_id
        task_dst.mkdir(parents=True)
        instr_src = task_src / instruction_filename
        if not instr_src.exists():
            raise SystemExit(f"missing instruction variant: {instr_src}")
        shutil.copy2(instr_src, task_dst / "instruction.md")
        if (task_src / "build.gradle.kts").exists():
            shutil.copy2(task_src / "build.gradle.kts",
                         task_dst / "build.gradle.kts")
        (task_dst / "submission" / "src" / "main" / "kotlin").mkdir(parents=True)
        (task_dst / "submission" / ".gitkeep").touch()
        log(f"built agent workspace: {workspace}")

    # ---------- grader staging ----------

    def stage_grader_mount(
        self, task_id: str, agent_workspace: Path | None,
    ) -> Path:
        """Copy the agent's submission back into the real repo, then mount the
        real repo for grading.

        When `agent_workspace` is None (--skip-agent), the existing checked-in
        submission/ is scored as-is.
        """
        if agent_workspace is not None:
            self._copy_submission_back(agent_workspace, task_id)
        return self.repo_root

    def _copy_submission_back(self, workspace: Path, task_id: str) -> int:
        """Replace the real repo's submission/ for `task_id` with whatever the
        agent wrote in the sandbox. Returns the number of files copied.

        The destination is wiped first so a crashed/empty agent run does not
        leave stale files lying around for the grader to pick up.
        """
        src = workspace / "tasks" / task_id / "submission"
        dst = self.repo_root / "tasks" / task_id / "submission"
        if dst.exists():
            shutil.rmtree(dst)
        dst.mkdir(parents=True)
        (dst / ".gitkeep").touch()

        if not src.exists():
            return 0
        n = 0
        for p in src.rglob("*"):
            if not p.is_file() or p.name == ".gitkeep":
                continue
            rel = p.relative_to(src)
            target = dst / rel
            target.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(p, target)
            n += 1
        log(f"copied {n} submission file(s) from sandbox → real repo "
            f"({dst.relative_to(self.repo_root)})")
        return n

    def clean_before_grading(self, task_id: str) -> None:
        """Wipe tasks/<id>/build/ so stale classes from a prior run can't
        influence the rubric."""
        build_dir = self.repo_root / "tasks" / task_id / "build"
        if build_dir.exists():
            shutil.rmtree(build_dir)
            log(f"cleaned stale build dir: {build_dir.relative_to(self.repo_root)}")

    # ---------- build + rubric ----------

    def _gradle(self, cid: str, gradle_cmd: str,
                log_path: Path) -> subprocess.CompletedProcess:
        """Run a gradle command in the container, write its combined log, return result.

        Uses the Gradle daemon (no `--no-daemon`) so the JVM stays warm across
        the multiple gradle invocations a single task makes (build sanity
        check + each rubric `gradle` check). Each task gets a fresh grader
        container, so daemon state never bleeds between tasks.
        """
        r = docker_exec(cid, f"gradle {gradle_cmd} --console=plain",
                        self.workspace_path, timeout=GRADLE_TIMEOUT_SEC)
        write_run_log(log_path, r)
        return r

    def build_sanity_check(self, cid: str, task_id: str, log_dir: Path) -> bool:
        """Compile the whole task end-to-end before grading.

        `compileSubmissionTestKotlin` transitively pulls in :harness:compileKotlin,
        :tasks:<id>:compileSubmissionKotlin, and the test source set — if it
        passes, any later rubric failure is a real grading failure, not a
        setup bug.
        """
        target = f":tasks:{task_id}:compileSubmissionTestKotlin"
        log(f"build sanity check: {target}")
        log_path = log_dir / "build_check.log"
        r = self._gradle(cid, target, log_path)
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
        """Dispatch rubric `kind: gradle` to a gradle invocation.

        task_id is unused — koog rubric commands embed the task id directly
        (e.g. `:tasks:01-payment-status:submissionTest`).
        """
        assert kind == "gradle", f"KoogAdapter does not handle kind={kind!r}"
        return self._gradle(cid, command, log_path)

    # ---------- submission layout ----------

    def submission_root_in_repo(self, task_id: str) -> Path:
        return self.repo_root / "tasks" / task_id / "submission"

    def solution_root_in_repo(self, task_id: str) -> Path:
        return self.repo_root / "tasks" / task_id / "solution"


if __name__ == "__main__":
    sys.exit(cli.main(KoogAdapter()))