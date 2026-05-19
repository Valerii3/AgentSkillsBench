"""FrameworkAdapter: the per-framework surface the shared core depends on.

Each bench (koog/spring-ai/langgraph) subclasses `FrameworkAdapter` and
exposes one instance to `bench.cli.main(adapter)`. Everything that is
NOT on this protocol is shared across frameworks.
"""
from __future__ import annotations

import subprocess
from abc import ABC, abstractmethod
from pathlib import Path


class FrameworkAdapter(ABC):
    """Subclass and override the abstract methods. Concrete fields are set
    in the subclass's __init__ (or as class attributes if they're constants).

    Required fields (set as class attributes or in __init__):

      name: str
          Short identifier ("koog", "spring-ai", "langgraph"). Drives logging
          and the docker container name.

      repo_root: Path
          Absolute path to the framework's bench root (e.g. /…/koog-bench/).

      image_tag: str
          Docker image tag for this framework's sandbox.

      dockerfile: Path
          Absolute path to the Dockerfile used by `docker build`.

      docker_context: Path
          Build-context directory passed to `docker build`. Usually the
          scripts/ folder so COPYs are scoped tightly.

      workspace_path: str
          Container path where the bench is bind-mounted (e.g.
          /workspace/koog-bench). The agent sees its workspace here.

      memory_limit: str
          Docker --memory value ("4g", "5g", ...).

      build_timeout_sec: int
          Timeout for the framework's build/test invocations inside the
          grader container.

      cache_mount: tuple[Path, str] | None
          (host_dir, container_path) for the framework's dependency cache
          (~/.gradle, ~/.m2, ~/.cache/pip, ...). Set to None to disable.

      extra_blocklist_hosts: tuple[str, ...]
          Framework-specific hosts to add to the --no-web /etc/hosts
          blackhole (e.g. "packages.jetbrains.team" for Koog).

      instruction_filename_default: str
          The default instruction file name ("instruction.md"). Adapters
          that ship multiple variants set the default here.

      rubric_kinds: frozenset[str]
          The rubric `kind` values this adapter dispatches via `run_check`.
          The shared core handles "structural" itself.
    """

    name: str
    repo_root: Path
    image_tag: str
    dockerfile: Path
    docker_context: Path
    workspace_path: str
    memory_limit: str = "4g"
    build_timeout_sec: int = 600
    cache_mount: tuple[Path, str] | None = None
    extra_blocklist_hosts: tuple[str, ...] = ()
    instruction_filename_default: str = "instruction.md"
    rubric_kinds: frozenset[str] = frozenset()

    # ---------------- derived paths ----------------

    @property
    def tasks_dir(self) -> Path:
        return self.repo_root / "tasks"

    @property
    def results_dir(self) -> Path:
        return self.repo_root / "results"

    @property
    def bench_config_path(self) -> Path:
        return self.repo_root / "bench.config.yaml"

    # ---------------- task validation ----------------

    @abstractmethod
    def required_task_files(self) -> tuple[str, ...]:
        """Files validate_task() must find under tasks/<id>/."""

    def validate_task(self, task_id: str, instruction_filename: str) -> Path:
        """Default implementation: each required file must exist, plus
        the chosen instruction variant."""
        task_dir = self.tasks_dir / task_id
        for fname in self.required_task_files():
            if not (task_dir / fname).exists():
                raise SystemExit(f"missing {fname}: {task_dir / fname}")
        instr = task_dir / instruction_filename
        if not instr.exists():
            raise SystemExit(f"missing instruction: {instr}")
        return task_dir

    # ---------------- instruction template ----------------

    @abstractmethod
    def instruction_template(self) -> str:
        """Framework-specific prompt prefix.

        Must contain four format slots: {task_id}, {workspace_path},
        {network_hint}, {skill_hint}. {docs_hint} is optional — if the
        template includes it, --with-docs works; if not, --with-docs is
        rejected by the CLI.
        """

    def supports_docs_hint(self) -> bool:
        return "{docs_hint}" in self.instruction_template()

    # ---------------- workspace population ----------------

    @abstractmethod
    def populate_agent_workspace(
        self,
        workspace: Path,
        task_id: str,
        task_src: Path,
        instruction_filename: str,
    ) -> None:
        """Populate `workspace` with everything the agent should see.

        MUST NOT copy `tests/`, `solution/`, sibling tasks, or any task
        metadata file used for grading (e.g. `task.meta.yaml`).
        Channel-1 skill/docs copies are handled by the runner, NOT here.
        """

    @abstractmethod
    def stage_grader_mount(
        self,
        task_id: str,
        agent_workspace: Path | None,
    ) -> Path:
        """Prepare the grader's mount point and return its host path.

        Two implementation strategies are common:
          - koog style: copy the agent's submission back into the real repo
            and return repo_root.
          - spring style: build a fresh grader workspace by cloning the repo
            and overlaying the candidate submission, return that path.

        Called once per task, after the agent phase (or with
        agent_workspace=None when scoring a pre-existing submission).
        """

    def clean_before_grading(self, task_id: str) -> None:
        """Wipe stale build artifacts before grading.

        Default: no-op. koog overrides to wipe `tasks/<id>/build/`.
        """

    def cleanup_grader_mount(self, grader_mount: Path) -> None:
        """Tear down whatever stage_grader_mount produced. Default: no-op.

        koog mounts `repo_root` directly so there's nothing to delete; spring
        builds a fresh grader workspace and overrides this to rmtree it.
        Only called when --keep-container is NOT set.
        """

    # ---------------- compile + rubric ----------------

    def prepare_grader_env(self, cid: str, task_id: str,
                           log_dir: Path) -> bool:
        """Optional pre-build step inside the grader container.

        Default: no-op (return True). langgraph overrides to
        `pip install -r requirements.txt` per task before pytest can run.
        Called once after the grader container starts, BEFORE
        build_sanity_check.
        """
        return True

    @abstractmethod
    def build_sanity_check(self, cid: str, task_id: str,
                           log_dir: Path) -> bool:
        """Compile-only build check before grading runs. Return True iff OK."""

    @abstractmethod
    def run_check(self, cid: str, task_id: str, kind: str, command: str,
                  log_path: Path) -> subprocess.CompletedProcess:
        """Execute one rubric check via the framework's build tool.

        `kind` is guaranteed to be one of self.rubric_kinds (the shared
        runner handles "structural" itself). `task_id` is passed for adapters
        whose check commands need a `cd tasks/<id>` prefix (langgraph).
        Adapters whose rubric commands already embed the task id (koog,
        spring) ignore it.
        """

    # ---------------- submission layout (for snapshots) ----------------

    @abstractmethod
    def submission_root_in_repo(self, task_id: str) -> Path:
        """Where the candidate's submission lives in the real repo.
        Can be a directory (koog) or a single file (spring)."""

    @abstractmethod
    def solution_root_in_repo(self, task_id: str) -> Path:
        """Where the golden solution lives. Used only for the diff display."""

    def snapshot_candidate_source(
        self, task_id: str, agent_workspace: Path | None,
    ) -> Path:
        """Path that snapshot_submission should read the candidate from.

        Default: the persistent location in the real repo (koog/spring
        pattern — by the time snapshot runs, stage_grader_mount has already
        copied the candidate into the repo at submission_root_in_repo).

        langgraph overrides to read straight from the agent workspace, since
        it does NOT copy the candidate into the real repo (that would clobber
        the golden, which lives at the same path).
        """
        return self.submission_root_in_repo(task_id)

    # ---------------- CLI extension hook ----------------

    def register_extra_args(self, parser) -> None:
        """Optional: register framework-specific CLI flags.

        Default: none. Spring uses this for --spring-ai-root.
        """