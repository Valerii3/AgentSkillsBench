#!/usr/bin/env python3
"""
End-to-end evaluation pipeline for koog-bench.

For each task:
  1. Validate task files exist
  2. Build/use Docker sandbox image
  3. Start container, mount koog-bench, copy instruction.md
  4. Run the chosen coding-agent CLI inside the container against the instruction
  5. Run `gradle :tasks:<id>:submissionTest` to grade
  6. Parse rubric.yaml, run each check, emit results/<agent>/<id>.rubric.json

Results are segregated per agent under `results/<agent>/...`, so multiple
agents (claude-code, codex, ...) can be benchmarked side by side and compared
via scripts/score.py.

Usage:
    scripts/eval.py 00-demo                          # one task
    scripts/eval.py 00-demo 01-payment-status        # several tasks
    scripts/eval.py all --agent codex                # every task in bench.config.yaml
    scripts/eval.py 00-demo --agent claude-code --keep-container
    scripts/eval.py 00-demo --skip-agent             # only score whatever is already in submission/

A failure in one task doesn't abort the sweep — the next task still runs, and a
final summary line lists which tasks passed/failed.

Requires:
    - docker
    - PyYAML
    - The agent's API key in env (unless --skip-agent):
        claude-code → ANTHROPIC_API_KEY
        codex       → OPENAI_API_KEY
"""
from __future__ import annotations

import argparse
import csv
import json
import os
import shlex
import shutil
import subprocess
import sys
import threading
import time
from dataclasses import dataclass, asdict, field
from datetime import datetime, timezone
from pathlib import Path
from typing import Callable, Literal

import yaml

# ---------------------------------------------------------------------------
# Paths & constants
# ---------------------------------------------------------------------------

Status = Literal["ok", "agent_failed", "scored_only"]
SUCCESS_STATUSES: frozenset[str] = frozenset({"ok", "scored_only"})

REPO_ROOT = Path(__file__).resolve().parent.parent       # koog-bench/
SCRIPTS   = REPO_ROOT / "scripts"
TASKS_DIR = REPO_ROOT / "tasks"
RESULTS   = REPO_ROOT / "results"

DOCKER_IMAGE         = "koog-bench-sandbox:latest"
WORKSPACE_PATH       = "/workspace/koog-bench"
CONTAINER_USER       = "dev"
GRADLE_TIMEOUT_SEC   = 600
DOCKER_OP_TIMEOUT    = 30           # docker cp / stop / short execs

INSTRUCTION_PREFIX = """\
You are a coding agent solving a single self-contained task.

RULES:
- Do NOT ask questions, do NOT plan out loud, do NOT request clarifications.
- Read the task spec from /tmp/task.md.
- Write your Kotlin source files into the existing `submission/src/main/kotlin/...` directory under the task folder.
- Do NOT modify any file outside `tasks/<task-id>/submission/`.
- Do NOT run gradle yourself; the harness will compile and grade after you stop.
- When finished, output a short (<=5 line) summary of what you wrote.
{network_hint}{skill_hint}{docs_hint}
Task is at /tmp/task.md. The task folder is /workspace/koog-bench/tasks/{task_id}/.
Begin now.
"""

SKILL_HINT_TEMPLATE = (
    "- Reference documentation for the framework is bundled at "
    "{skill_path}/SKILL.md (with deeper references under {skill_path}/references/). "
    "Read it before coding.\n"
)

DOCS_HINT_TEMPLATE = (
    "- Reference documentation is available at {docs_path}/. "
    "Browse the files there before coding. There is no CLI tool — these are "
    "read-only docs to apply by reading.\n"
)

NO_WEB_HINT = (
    "- You have no external internet access for this task. Do NOT attempt "
    "`git clone`, `curl`, `wget`, or any external fetch — they will fail. "
    "The model API is the only network egress available.\n"
)

# Same DNS blackhole as --no-web (github, gitlab, repo1.maven.org, jitpack, …)
# but the prompt grants agent discretion: it may only follow URLs that the
# skill / instruction itself names. Avoids hard-coding doc hostnames in the
# prompt so the test stays skill-agnostic.
WEB_FROM_SKILL_HINT = (
    "- External internet is restricted. You MAY `curl`/`wget` ONLY URLs "
    "that are explicitly named in your skill files or task instruction; "
    "all other hosts are blocked at the DNS level (github.com, gitlab.com, "
    "repo1.maven.org, jitpack.io, …) and will fail. Do NOT `git clone` or "
    "fetch Koog jars/sources from Maven mirrors. The model API is "
    "available.\n"
)


# ---------------------------------------------------------------------------
# Agent registry
# ---------------------------------------------------------------------------
#
# Each entry tells the harness how to (a) authenticate, (b) invoke the CLI
# non-interactively, and (c) collect transcripts for diagnostics.
#
# `build_run_cmd(quoted_instruction, reasoning_effort)` returns the inner shell
# pipeline that runs inside `docker exec ... bash -lc ...`. Keep it side-effect
# free except for piping output to /tmp/<agent>.out for snapshotting.
# `reasoning_effort` is one of "low"/"medium"/"high"; agents that don't expose
# a reasoning knob (claude-code, mini-swe-agent) ignore it.
#
# If a CLI changes flags between versions, edit the matching entry — that's the
# only place per-agent invocation lives.

@dataclass(frozen=True)
class AgentSpec:
    name: str
    api_key_env: str                             # required env var unless --skip-agent
    forward_env_prefixes: tuple[str, ...]        # which host env vars to forward into the container
    model_env: str                               # main model env var (recorded in grades.csv)
    small_model_envs: tuple[str, ...] = ()       # fallback envs for the "small_model" csv column
    process_name: str = ""                       # `pgrep -x <name>` for liveness probe; empty disables poller
    sessions_dir: str = ""                       # container path with *.jsonl session files; "" disables collection
    # Folder name under results/<agent>/<task>/ where session JSONLs are stored.
    # Pinned per agent (not derived from name) so it stays stable when an agent's
    # display name changes (e.g. "claude-code" keeps "claude_thinking/").
    thinking_dirname: str = ""
    # If set, mount the agent's host config dir (e.g. ~/.codex) into the container
    # so credentials from `<agent> login` are available. Tuple of (host_subdir, container_path).
    host_config_mount: tuple[str, str] | None = None
    # Container path where the agent's CLI auto-discovers skills (Claude Code reads
    # ~/.claude/skills/<name>/SKILL.md). Empty string means the agent has no
    # auto-discovery mechanism (codex), and we fall back to mentioning the in-
    # workspace skill path in the instruction prefix.
    skill_install_path: str = ""
    # Caller passes the already-quoted instruction string and the reasoning
    # effort (low/medium/high). Agents without a reasoning knob ignore the
    # second arg.
    build_run_cmd: "Callable[[str, str], str]" = None  # type: ignore[assignment]


AGENTS: dict[str, AgentSpec] = {
    "claude-code": AgentSpec(
        name="claude-code",
        api_key_env="ANTHROPIC_API_KEY",
        forward_env_prefixes=("ANTHROPIC_",),
        model_env="ANTHROPIC_MODEL",
        small_model_envs=("ANTHROPIC_DEFAULT_HAIKU_MODEL", "ANTHROPIC_SMALL_FAST_MODEL"),
        process_name="claude",
        sessions_dir="/home/dev/.claude/projects",
        thinking_dirname="claude_thinking",
        skill_install_path="/home/dev/.claude/skills",
        build_run_cmd=lambda quoted, _reasoning: (
            f"cd {WORKSPACE_PATH} && CI=true claude {quoted} "
            f"--dangerously-skip-permissions --print --verbose "
            f"--output-format stream-json 2>&1 | tee /tmp/claude.out"
        ),
    ),
    "codex": AgentSpec(
        name="codex",
        api_key_env="OPENAI_API_KEY",
        forward_env_prefixes=("OPENAI_", "CODEX_"),
        model_env="OPENAI_MODEL",
        small_model_envs=("CODEX_SMALL_MODEL",),
        process_name="codex",
        sessions_dir="/home/dev/.codex/sessions",
        thinking_dirname="codex_thinking",
        # Per https://developers.openai.com/codex/skills, codex auto-discovers
        # skills from $HOME/.agents/skills/<name>/SKILL.md (plus repo-level
        # .agents/skills and /etc/codex/skills). Mounting at ~/.agents/skills/
        # mirrors Claude Code's ~/.claude/skills/ pattern.
        skill_install_path="/home/dev/.agents/skills",
        # Intentionally NOT mounting ~/.codex from host — that would (a) drag in
        # every historical session JSONL and (b) force ChatGPT-account auth via
        # the host's auth.json. With no host mount, the container's ~/.codex
        # starts empty.
        #
        # Auth: `codex login --with-api-key` reads the key from stdin and writes
        # ~/.codex/auth.json with API-key auth (not ChatGPT), guaranteeing the
        # subsequent `codex exec` runs against the OpenAI API directly.
        #
        # `codex exec` is the non-interactive form; the bypass flag mirrors
        # claude's --dangerously-skip-permissions so it runs unattended.
        # `${OPENAI_MODEL:+--model "$OPENAI_MODEL"}` adds --model only when the
        # env var is set, so leaving OPENAI_MODEL unset uses codex's default.
        # If your installed codex version uses different flags, edit here.
        # `-c model_verbosity=medium` overrides the CLI default of `low`, which
        # gpt-5.2-codex rejects (only accepts `medium`). Other models accept
        # `medium` too, so this is a safe default. Adjust if you target a
        # model that only allows a different value.
        # `-c model_reasoning_effort=<effort>` is plumbed from --reasoning at
        # CLI level (default medium). Lower values cut reasoning-output tokens
        # ~3-4× per turn, which is the dominant cost driver for reasoning models.
        build_run_cmd=lambda quoted, reasoning: (
            f'cd {WORKSPACE_PATH} && '
            f'printenv OPENAI_API_KEY | codex login --with-api-key && '
            f'CI=true codex exec --dangerously-bypass-approvals-and-sandbox '
            f'-c model_verbosity=medium '
            f'-c model_reasoning_effort={reasoning} '
            f'${{OPENAI_MODEL:+--model "$OPENAI_MODEL"}} '
            f'{quoted} 2>&1 | tee /tmp/codex.out'
        ),
    ),
    # Minimal SWE agent (https://github.com/SWE-agent/mini-swe-agent).
    # ~100 lines of Python around a bash-only loop, model-agnostic via LiteLLM.
    # Included as a no-skills baseline: no native skill auto-discovery, no
    # config mounts, no host login flow — just the model API + bash.
    #
    # Auth: LiteLLM picks the provider from the model name. We require
    # ANTHROPIC_API_KEY (this thesis is Anthropic-centric) but forward
    # OPENAI_* too so a GPT model name works without further changes.
    #
    # Model: set `MSWEA_MODEL_NAME` on the host (mini's native env var, also
    # what `mini-extra config setup` writes). Names need the provider prefix:
    #   anthropic/claude-sonnet-4-5-20250929
    #   openai/gpt-5-mini
    #
    # MSWEA_CONFIGURED=true is REQUIRED. mini's `configure_if_first_time()`
    # unconditionally fires an interactive setup wizard when MSWEA_CONFIGURED
    # is unset — it does NOT skip the wizard just because -m or MSWEA_MODEL_NAME
    # are set. In a headless container the wizard's prompt EOFs and the run
    # exits with no submission written, so we explicitly mark the agent as
    # configured to bypass the wizard.
    #
    # `set -o pipefail` so a non-zero exit from mini propagates through the
    # `| tee` pipe; otherwise tee swallows the failure and the run is wrongly
    # reported as status=ok.
    #
    # `-y --exit-immediately` makes the run fully non-interactive: no command
    # confirmations, no final "are you done?" prompt. The trajectory is saved
    # to /tmp/mini-trajectory.json (collected by collect_thinking_jsonls).
    "mini-swe-agent": AgentSpec(
        name="mini-swe-agent",
        api_key_env="ANTHROPIC_API_KEY",
        forward_env_prefixes=("ANTHROPIC_", "OPENAI_", "MSWEA_"),
        model_env="MSWEA_MODEL_NAME",
        process_name="mini",
        sessions_dir="",
        thinking_dirname="mini_thinking",
        skill_install_path="",
        build_run_cmd=lambda quoted, _reasoning: (
            f'set -o pipefail; cd {WORKSPACE_PATH} && '
            f'MSWEA_CONFIGURED=true mini -y --exit-immediately '
            f'-m "$MSWEA_MODEL_NAME" '
            f'-o /tmp/mini-trajectory.json '
            f'-t {quoted} 2>&1 | tee /tmp/mini.out'
        ),
    ),
}

# ---------------------------------------------------------------------------
# Result types
# ---------------------------------------------------------------------------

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
# Helpers
# ---------------------------------------------------------------------------

def log(msg: str) -> None:
    print(f"[eval] {msg}", flush=True)


_REDACT_KEYS = ("API_KEY", "TOKEN", "SECRET")


def _redact_for_log(token: str) -> str:
    """Redact `-e VAR=secret` style tokens so API keys don't land in stdout/logs."""
    if "=" in token:
        name, _, value = token.partition("=")
        if any(k in name.upper() for k in _REDACT_KEYS) and value:
            return f"{name}=***REDACTED***"
    return token


def run(cmd: list[str], **kwargs) -> subprocess.CompletedProcess:
    """Run a host-side command; raises on failure unless check=False."""
    log("$ " + " ".join(shlex.quote(_redact_for_log(c)) for c in cmd))
    return subprocess.run(cmd, **kwargs)


def docker_image_exists(image: str) -> bool:
    r = subprocess.run(
        ["docker", "image", "inspect", image],
        capture_output=True,
    )
    return r.returncode == 0


def build_image() -> None:
    log(f"Building docker image '{DOCKER_IMAGE}'...")
    run(
        ["docker", "build", "-t", DOCKER_IMAGE, "-f", str(SCRIPTS / "Dockerfile"), str(SCRIPTS)],
        check=True,
    )


# ---------------------------------------------------------------------------
# Container lifecycle
# ---------------------------------------------------------------------------

def start_container(task_id: str, agent: AgentSpec, mount_gradle_cache: bool,
                    with_api_key: bool, mount_source: Path, role: str = "agent",
                    skill_src: Path | None = None) -> str:
    """Start a long-running container with `mount_source` bind-mounted at WORKSPACE_PATH.

    `role` is "agent" (sandboxed workspace) or "grader" (full repo); it only affects the
    container name and logs.

    If `skill_src` is set and the agent has a non-empty `skill_install_path`, the
    skill folder is bind-mounted read-only at `<skill_install_path>/<skill-name>/`
    so the agent's CLI auto-discovers it (e.g. ~/.claude/skills/koog/ for Claude
    Code). For agents without auto-discovery (codex), the caller is responsible
    for surfacing the skill path in the prompt or workspace.
    """
    name = f"koog-bench-{agent.name}-{role}-{task_id}-{int(time.time())}"

    # Mount a host gradle cache dir so dependency downloads persist across runs.
    gradle_cache = Path.home() / ".koog-bench-gradle-cache"
    gradle_cache.mkdir(exist_ok=True)

    cmd = [
        "docker", "run", "-d", "--rm",
        "--name", name,
        "-v", f"{mount_source}:{WORKSPACE_PATH}",
        "-w", WORKSPACE_PATH,
        # cap resources to keep one rogue task from eating the host
        "--cpus", "2",
        "--memory", "4g",
    ]
    if mount_gradle_cache:
        cmd += ["-v", f"{gradle_cache}:/home/dev/.gradle"]
    if skill_src and agent.skill_install_path:
        skill_target = f"{agent.skill_install_path}/{skill_src.name}"
        cmd += ["-v", f"{skill_src.resolve()}:{skill_target}:ro"]
        log(f"installing skill: {skill_src} → {skill_target} (auto-discovered by {agent.name})")
    if agent.host_config_mount:
        host_subdir, container_path = agent.host_config_mount
        host_path = Path.home() / host_subdir
        if host_path.exists():
            cmd += ["-v", f"{host_path}:{container_path}"]
            log(f"mounting host config: {host_path} → {container_path}")
        else:
            log(f"[warn] host config dir not found: {host_path} "
                f"(run `{agent.name} login` on host if the agent needs interactive auth)")
    if with_api_key:
        if not os.environ.get(agent.api_key_env):
            raise SystemExit(f"{agent.api_key_env} not set in env (use --skip-agent to bypass).")
        # Forward every env var matching this agent's prefixes (e.g. ANTHROPIC_*,
        # OPENAI_*). Lets the user pin models without editing this script.
        for k, v in os.environ.items():
            if any(k.startswith(p) for p in agent.forward_env_prefixes):
                cmd += ["-e", f"{k}={v}"]
                if k != agent.api_key_env:
                    shown = "***REDACTED***" if any(s in k.upper() for s in _REDACT_KEYS) else v
                    log(f"forwarding env: {k}={shown}")
    cmd += [DOCKER_IMAGE, "sleep", "infinity"]

    r = run(cmd, check=True, capture_output=True, text=True)
    cid = r.stdout.strip()
    log(f"container started [{role}]: {cid[:12]} (name={name}, mount={mount_source})")
    return cid


# ---------------------------------------------------------------------------
# Optional egress block for the agent run
# ---------------------------------------------------------------------------
#
# When --no-web is passed, the agent must not be able to `git clone` the
# framework's source from GitHub or fetch JARs directly from Maven Central.
# We blackhole the relevant hostnames in /etc/hosts (as root, so the dev user
# can't undo it). The model API hostnames (api.openai.com, api.anthropic.com)
# are NOT in this list, so the agent CLI itself keeps working.

WEB_BLOCKLIST_HOSTS: tuple[str, ...] = (
    # Code hosting (the git-clone leak we observed).
    "github.com", "www.github.com", "gist.github.com",
    "raw.githubusercontent.com", "codeload.github.com",
    "objects.githubusercontent.com",
    "gitlab.com", "www.gitlab.com",
    "bitbucket.org",
    "codeberg.org",
    "gitee.com",
    "sourceforge.net",
    # JVM dependency mirrors (in case the agent tries to curl a Koog JAR
    # directly and `javap`/extract it). The grader container is unaffected.
    "repo1.maven.org",
    "repo.maven.apache.org",
    "jcenter.bintray.com",
    "jitpack.io",
    "packages.jetbrains.team",
)


def block_external_web(cid: str) -> None:
    """Append blackhole entries to /etc/hosts in the agent container so the
    agent can't reach popular code-hosting / dep-mirror domains. Performed
    as root; the unprivileged dev user the agent runs under can't revert it.
    Idempotent — a marker comment prevents double-appending."""
    marker = "# koog-bench --no-web blocklist"
    body = "\n".join(f"127.0.0.1 {h}" for h in WEB_BLOCKLIST_HOSTS)
    payload = f"{marker}\n{body}\n"
    cmd = (
        f"grep -qF {shlex.quote(marker)} /etc/hosts || "
        f"printf %s {shlex.quote(payload)} >> /etc/hosts"
    )
    r = subprocess.run(
        ["docker", "exec", "-u", "root", cid, "bash", "-lc", cmd],
        capture_output=True, text=True, timeout=DOCKER_OP_TIMEOUT,
    )
    if r.returncode != 0:
        log(f"[warn] --no-web setup failed: {(r.stderr or r.stdout or '').strip()}")
    else:
        log(f"--no-web: blackholed {len(WEB_BLOCKLIST_HOSTS)} domains in /etc/hosts")


def stop_container(cid: str) -> None:
    log(f"stopping container {cid[:12]}")
    subprocess.run(["docker", "stop", cid], capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def docker_exec(cid: str, cmd: str, timeout: int = DOCKER_OP_TIMEOUT,
                capture: bool = True) -> subprocess.CompletedProcess:
    """Run a shell command inside the container as the dev user, in WORKSPACE_PATH."""
    full = ["docker", "exec", "-u", CONTAINER_USER, "-w", WORKSPACE_PATH,
            cid, "bash", "-lc", cmd]
    return subprocess.run(full, timeout=timeout, capture_output=capture, text=True)


def docker_cp_from(cid: str, src_in_container: str, dst: Path) -> None:
    dst.parent.mkdir(parents=True, exist_ok=True)
    subprocess.run(["docker", "cp", f"{cid}:{src_in_container}", str(dst)],
                   capture_output=True, timeout=DOCKER_OP_TIMEOUT)


def _write_run_log(path: Path, r: subprocess.CompletedProcess) -> None:
    """Save stdout + stderr of a CompletedProcess to a single log file."""
    path.write_text((r.stdout or "") + "\n--- stderr ---\n" + (r.stderr or ""))


# ---------------------------------------------------------------------------
# Sanitized agent workspace
# ---------------------------------------------------------------------------
#
# To keep the agent run honest we don't mount the live repo; we build a
# minimal workspace per task containing only what's needed to compile the
# candidate's submission. Everything that could leak grading signal is
# excluded:
#   - sibling tasks/ folders (their instructions and prior submissions)
#   - the current task's tests/ and solution/
#   - any pre-existing build/, .gradle/, .kotlin/ artifacts (these can
#     contain golden test reports, compiled solution classes, etc.)
#   - eval scripts, results/, and project meta-docs
#
# settings.gradle.kts is regenerated to include only the current task and
# :harness, so Gradle configures cleanly without referencing the excluded
# task directories.

WORKSPACES_ROOT = REPO_ROOT / ".eval-workspaces"

# Directory names we never copy into the agent workspace.
_DIRTY_DIRNAMES = frozenset({"build", ".gradle", ".kotlin", ".idea"})


def _ignore_dirty(_src: str, names: list[str]) -> list[str]:
    return [n for n in names if n in _DIRTY_DIRNAMES or n.endswith(".iml")]


def _write_sanitized_settings(workspace: Path, task_id: str) -> None:
    """Generate a settings.gradle.kts that only includes :harness and the current task.

    Mirrors the upstream pluginManagement / dependencyResolutionManagement
    blocks so dependency resolution still works inside the sandbox.
    """
    content = f'''rootProject.name = "koog-bench"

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
    (workspace / "settings.gradle.kts").write_text(content)


def build_agent_workspace(task_id: str, instruction_filename: str = "instruction.md",
                          skill_src: Path | None = None,
                          docs_src: Path | None = None,
                          no_skill_hint: bool = False) -> Path:
    """Materialise a sandboxed copy of the repo containing only the bits the
    agent legitimately needs to solve `task_id`.

    `instruction_filename` selects which instruction variant to copy in (e.g.
    "instruction.md" or "instruction_new.md"). It is always renamed to
    "instruction.md" inside the sandbox so the in-container path stays stable.

    If `skill_src` is provided, the skill folder is also copied into the
    sandbox at `.skill/<skill-name>/` so any agent can find it on the
    filesystem. Claude Code additionally gets it bind-mounted at
    `~/.claude/skills/<name>/` for auto-discovery (handled in start_container).

    Returns the workspace root path on the host (suitable for bind-mounting).
    """
    WORKSPACES_ROOT.mkdir(exist_ok=True)
    workspace = WORKSPACES_ROOT / f"{task_id}-{int(time.time())}"
    if workspace.exists():
        shutil.rmtree(workspace)
    workspace.mkdir(parents=True)

    # Root build files (regenerate settings.gradle.kts; copy the rest verbatim).
    _write_sanitized_settings(workspace, task_id)
    shutil.copy2(REPO_ROOT / "build.gradle.kts", workspace / "build.gradle.kts")
    if (REPO_ROOT / "gradle.properties").exists():
        shutil.copy2(REPO_ROOT / "gradle.properties", workspace / "gradle.properties")

    # buildSrc + harness, excluding any dirty build artifacts.
    shutil.copytree(REPO_ROOT / "buildSrc", workspace / "buildSrc", ignore=_ignore_dirty)
    shutil.copytree(REPO_ROOT / "harness", workspace / "harness", ignore=_ignore_dirty)

    # Only the current task. instruction (chosen variant) + build.gradle.kts
    # only — no tests/, no solution/, no sibling submissions.
    task_src = REPO_ROOT / "tasks" / task_id
    task_dst = workspace / "tasks" / task_id
    task_dst.mkdir(parents=True)
    instr_src = task_src / instruction_filename
    if not instr_src.exists():
        raise SystemExit(f"missing instruction variant: {instr_src}")
    shutil.copy2(instr_src, task_dst / "instruction.md")
    if instruction_filename != "instruction.md":
        log(f"using instruction variant: {instruction_filename} → sandbox/instruction.md")
    if (task_src / "build.gradle.kts").exists():
        shutil.copy2(task_src / "build.gradle.kts", task_dst / "build.gradle.kts")
    (task_dst / "submission" / "src" / "main" / "kotlin").mkdir(parents=True)
    (task_dst / "submission" / ".gitkeep").touch()

    if skill_src is not None and not no_skill_hint:
        skill_dst = workspace / ".skill" / skill_src.name
        shutil.copytree(skill_src, skill_dst, ignore=_ignore_dirty)
        log(f"copied skill into workspace: {skill_dst.relative_to(workspace)}")
    elif skill_src is not None and no_skill_hint:
        # `--no-skill-hint` mode: skill is reachable ONLY via the agent's
        # native auto-discovery bind-mount (~/.claude/skills/ or
        # ~/.agents/skills/), set up in start_container. We deliberately skip
        # copying it into the workspace .skill/ so the agent can't stumble
        # onto it by `ls`-ing the work tree.
        log(f"no-skill-hint: skipping workspace .skill/ copy "
            f"(auto-discovery via bind-mount only)")

    if docs_src is not None:
        # Plain docs: copy the whole folder verbatim into the workspace root
        # using its own basename. No auto-discovery, no SKILL.md required —
        # the agent finds it via the prompt hint only.
        docs_dst = workspace / docs_src.name
        shutil.copytree(docs_src, docs_dst, ignore=_ignore_dirty)
        log(f"copied docs into workspace: {docs_dst.relative_to(workspace)}")

    log(f"built agent workspace: {workspace}")
    return workspace


def copy_submission_back(workspace: Path, task_id: str) -> int:
    """Replace the real repo's submission/ for `task_id` with whatever the
    agent wrote in the sandbox. Returns the number of files copied.

    The destination is wiped first so a crashed/empty agent run does not
    leave stale files lying around for the grader to pick up.
    """
    src = workspace / "tasks" / task_id / "submission"
    dst = REPO_ROOT / "tasks" / task_id / "submission"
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
    log(f"copied {n} submission file(s) from sandbox → real repo ({dst.relative_to(REPO_ROOT)})")
    return n


def clean_task_build_dir(task_id: str) -> None:
    """Wipe `tasks/<id>/build/` in the real repo before grading so stale
    classes from a prior run can't influence the rubric."""
    build_dir = REPO_ROOT / "tasks" / task_id / "build"
    if build_dir.exists():
        shutil.rmtree(build_dir)
        log(f"cleaned stale build dir: {build_dir.relative_to(REPO_ROOT)}")


# ---------------------------------------------------------------------------
# Live status poller
# ---------------------------------------------------------------------------

def _format_thinking_action(line: str) -> str | None:
    """Try to render one JSONL line from ~/.claude/projects/*.jsonl as a short status."""
    try:
        rec = json.loads(line)
    except (ValueError, json.JSONDecodeError):
        return None

    # Tool use entries
    msg = rec.get("message") or {}
    for content in msg.get("content", []) or []:
        if not isinstance(content, dict):
            continue
        if content.get("type") == "tool_use":
            tool = content.get("name", "?")
            inp = content.get("input") or {}
            for hint_key in ("file_path", "path", "command", "pattern", "url"):
                if hint_key in inp:
                    val = str(inp[hint_key])
                    if len(val) > 80:
                        val = val[:77] + "..."
                    return f"{tool}({hint_key}={val})"
            return f"{tool}()"
        if content.get("type") == "text":
            text = (content.get("text") or "").strip().splitlines()
            if text:
                first = text[0][:80]
                return f"text: {first}"
    return None


class StatusPoller(threading.Thread):
    """Background thread that prints a one-line status of what the agent is doing.

    Currently only formats Claude Code's JSONL session schema; for other agents
    it still proves liveness (process is up) but prints the raw tail line.
    """

    def __init__(self, cid: str, agent: AgentSpec, interval: float = 5.0):
        super().__init__(daemon=True)
        self.cid = cid
        self.agent = agent
        self.interval = interval
        self._stop_event = threading.Event()

    def stop(self) -> None:
        self._stop_event.set()

    def _poll(self) -> str | None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return None
        # One docker exec: check the agent process is alive and tail newest JSONL.
        # `pgrep -x <name>` avoids matching the wrapping shell or paths containing the name.
        # `find -printf` avoids relying on bash globstar.
        cmd = (
            f"pgrep -x {shlex.quote(self.agent.process_name)} >/dev/null || exit 0; "
            f"find {self.agent.sessions_dir} -name '*.jsonl' -printf '%T@ %p\\n' 2>/dev/null "
            "| sort -nr | head -1 | cut -d' ' -f2- "
            '| xargs -r tail -n 1'
        )
        try:
            r = subprocess.run(
                ["docker", "exec", "-u", CONTAINER_USER, self.cid, "bash", "-lc", cmd],
                capture_output=True, text=True, timeout=DOCKER_OP_TIMEOUT,
            )
        except subprocess.TimeoutExpired:
            return None
        return r.stdout.strip() or None

    def run(self) -> None:
        if not self.agent.process_name or not self.agent.sessions_dir:
            return
        last_status = ""
        while not self._stop_event.is_set():
            line = self._poll()
            if line:
                # Claude's JSONL has structured fields; codex's currently doesn't,
                # so fall back to a truncated raw tail so the user still sees liveness.
                status = _format_thinking_action(line) or line[:120]
            else:
                status = None
            if status and status != last_status:
                sys.stderr.write(f"\r[{self.agent.name}] {status:120s}")
                sys.stderr.flush()
                last_status = status
            self._stop_event.wait(self.interval)
        sys.stderr.write("\n")


# ---------------------------------------------------------------------------
# Stages
# ---------------------------------------------------------------------------

def validate_task(task_id: str, instruction_filename: str = "instruction.md") -> Path:
    task_dir = TASKS_DIR / task_id
    instr = task_dir / instruction_filename
    rubric = task_dir / "rubric.yaml"
    if not instr.exists():
        raise SystemExit(f"missing instruction: {instr}")
    if not rubric.exists():
        raise SystemExit(f"missing rubric: {rubric}")
    return task_dir


def run_agent(cid: str, agent: AgentSpec, task_id: str, log_dir: Path, timeout_sec: int,
              skill_src: Path | None = None, no_web: bool = False,
              reasoning: str = "medium", docs_src: Path | None = None,
              no_skill_hint: bool = False,
              web_allow_from_skill: bool = False) -> bool:
    """Invoke the configured coding-agent CLI inside the container with the task instruction.

    Writes the full CLI transcript to log_dir/<agent>.log and copies any
    structured JSONL session stream to log_dir/<agent>_thinking/.

    `skill_src` (if provided) appends a hint to the prompt pointing the agent
    at the in-workspace `.skill/<name>/SKILL.md` copy. Both Claude Code (via
    ~/.claude/skills/) and codex (via ~/.agents/skills/) also have the skill
    bind-mounted at their CLI's native auto-discovery path, so the prompt
    hint is harmless duplication — kept as a deterministic third channel in
    case auto-discovery is silently bypassed.
    """
    # Prompt hint for the skill: explicitly tells the agent the SKILL.md path
    # and that it must read it before coding. Bypasses the auto-discovery
    # matcher entirely. Suppressed when `no_skill_hint=True` (set via the
    # `--no-skill-hint` flag) so the run measures whether the agent's CLI
    # discovers the skill on its own (Claude reads ~/.claude/skills/, codex
    # reads ~/.agents/skills/ — both bind-mounted by start_container).
    skill_hint = ""
    if skill_src is not None and not no_skill_hint:
        skill_hint = SKILL_HINT_TEMPLATE.format(
            skill_path=f"{WORKSPACE_PATH}/.skill/{skill_src.name}"
        )
    docs_hint = ""
    if docs_src is not None:
        docs_hint = DOCS_HINT_TEMPLATE.format(
            docs_path=f"{WORKSPACE_PATH}/{docs_src.name}"
        )
    if no_web:
        network_hint = NO_WEB_HINT
    elif web_allow_from_skill:
        network_hint = WEB_FROM_SKILL_HINT
    else:
        network_hint = ""
    instruction_text = INSTRUCTION_PREFIX.format(
        task_id=task_id, skill_hint=skill_hint, docs_hint=docs_hint,
        network_hint=network_hint,
    )

    # Copy instruction.md → /tmp/task.md inside container
    docker_exec(cid, f"cp tasks/{task_id}/instruction.md /tmp/task.md", capture=True)

    log_dir.mkdir(parents=True, exist_ok=True)
    log_path = log_dir / f"{agent.name}.log"
    log(f"running {agent.name} (timeout={timeout_sec}s); log → {log_path}")

    quoted = shlex.quote(instruction_text)
    cmd = agent.build_run_cmd(quoted, reasoning)

    poller = StatusPoller(cid, agent)
    poller.start()
    timed_out = False
    try:
        result = subprocess.run(
            ["docker", "exec", "-u", CONTAINER_USER, "-w", WORKSPACE_PATH, cid, "bash", "-lc", cmd],
            timeout=timeout_sec,
            capture_output=True,
            text=True,
        )
    except subprocess.TimeoutExpired:
        timed_out = True
        result = None
        log(f"{agent.name} TIMED OUT after {timeout_sec}s")
    finally:
        poller.stop()
        poller.join(timeout=2)

    # Always collect JSONL thinking stream — even on timeout/failure.
    thinking_dir = log_dir / (agent.thinking_dirname or f"{agent.name}_thinking")
    collect_thinking_jsonls(cid, agent, thinking_dir)

    if timed_out:
        log_path.write_text(f"[TIMEOUT after {timeout_sec}s]\n")
        return False

    _write_run_log(log_path, result)
    if result.returncode != 0:
        log(f"{agent.name} exited with code {result.returncode} (see {log_path.name})")
        return False
    return True


def collect_thinking_jsonls(cid: str, agent: AgentSpec, dst_dir: Path) -> None:
    """Copy every *.jsonl session file from the agent's session dir to host."""
    copied = 0
    if agent.name == "claude-code":
        r = docker_exec(cid, "test -s /tmp/claude.out && printf yes || true")
        if r.stdout.strip() == "yes":
            dst_dir.mkdir(parents=True, exist_ok=True)
            docker_cp_from(cid, "/tmp/claude.out", dst_dir / "tmp_claude.out.jsonl")
            copied += 1

    if agent.name == "mini-swe-agent":
        # mini-swe-agent doesn't have a sessions dir; it writes a single
        # trajectory file at the path passed via -o, plus the teed stdout.
        for src in ("/tmp/mini-trajectory.json", "/tmp/mini.out"):
            r = docker_exec(cid, f"test -s {src} && printf yes || true")
            if r.stdout.strip() == "yes":
                dst_dir.mkdir(parents=True, exist_ok=True)
                docker_cp_from(cid, src, dst_dir / Path(src).name)
                copied += 1

    files: list[str] = []
    if agent.sessions_dir:
        r = docker_exec(cid, f"find {agent.sessions_dir} -name '*.jsonl' 2>/dev/null")
        files = [f for f in r.stdout.splitlines() if f.strip()]
        if not files and copied == 0:
            log(f"no JSONL session files found in {agent.sessions_dir}")

    dst_dir.mkdir(parents=True, exist_ok=True)
    for f in files:
        # flatten path: replace / with _ for a unique destination filename
        flat = f.lstrip("/").replace("/", "_")
        docker_cp_from(cid, f, dst_dir / flat)
        copied += 1

    if copied:
        log(f"copied {copied} JSONL/session artifact(s) → {dst_dir}")


# ---------------------------------------------------------------------------
# Rubric runner
# ---------------------------------------------------------------------------

def _gradle(cid: str, gradle_cmd: str, log_path: Path) -> subprocess.CompletedProcess:
    """Run a gradle command in the container, write its combined log, return result.

    Uses the Gradle daemon (no `--no-daemon`) so the JVM stays warm across the
    multiple gradle invocations a single task makes (build sanity check + each
    rubric `gradle` check). Each task gets a fresh grader container, so daemon
    state never bleeds between tasks. Saves ~30-60s/task.
    """
    r = docker_exec(cid, f"gradle {gradle_cmd} --console=plain",
                    timeout=GRADLE_TIMEOUT_SEC)
    _write_run_log(log_path, r)
    return r


def build_sanity_check(cid: str, task_id: str, log_dir: Path) -> bool:
    """Compile the whole task end-to-end before grading.

    `compileSubmissionTestKotlin` transitively pulls in :harness:compileKotlin,
    :tasks:<id>:compileSubmissionKotlin, and the test source set — if it passes,
    any later rubric failure is a real grading failure, not a setup bug.
    """
    target = f":tasks:{task_id}:compileSubmissionTestKotlin"
    log(f"build sanity check: {target}")
    log_path = log_dir / "build_check.log"
    r = _gradle(cid, target, log_path)
    if r.returncode == 0:
        log("  build sanity check: OK")
        return True

    print()
    print("  ╔══════════════════════════════════════════════════════════════════╗")
    print("  ║  BUILD SANITY CHECK FAILED                                       ║")
    print("  ║  The project does not compile end-to-end. The rubric below may   ║")
    print("  ║  show failures that are setup/harness bugs, NOT agent bugs.      ║")
    print(f"  ║  Full log: {str(log_path.relative_to(REPO_ROOT)):<54s}║")
    print("  ╚══════════════════════════════════════════════════════════════════╝")
    _print_failure_tail("build_check", log_path, r.stdout or "", r.stderr or "")
    return False


def _print_failure_tail(check_id: str, log_path: Path, stdout: str, stderr: str,
                        max_lines: int = 30) -> None:
    # Prefer stderr (Gradle puts the actual error here), fall back to stdout.
    body = stderr.strip() or stdout.strip()
    if not body:
        return
    lines = body.splitlines()
    tail = lines[-max_lines:]
    print(f"\n  ┄┄ failure: {check_id}  (full log: {log_path.relative_to(REPO_ROOT)})")
    for ln in tail:
        print(f"  │ {ln}")
    if len(lines) > max_lines:
        print(f"  ┄┄ ({len(lines) - max_lines} earlier lines suppressed)")


def run_rubric(cid: str, task_id: str, task_dir: Path, log_dir: Path) -> list[CheckResult]:
    rubric = yaml.safe_load((task_dir / "rubric.yaml").read_text())
    results: list[CheckResult] = []

    for check in rubric["checks"]:
        cid_short = check["id"]
        kind = check["kind"]
        points = int(check["points"])
        log_path = log_dir / f"{cid_short}.log"

        if kind == "gradle":
            log(f"  rubric[{cid_short}] gradle: {check['command']}")
            r = _gradle(cid, check["command"], log_path)
            if r.returncode != 0:
                _print_failure_tail(cid_short, log_path, r.stdout or "", r.stderr or "")
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail="" if r.returncode == 0 else f"exit={r.returncode}  ({log_path.relative_to(REPO_ROOT)})",
            ))

        elif kind == "structural":
            pattern = check["grep_pattern"]
            grep_dir = check["grep_dir"]
            r = docker_exec(cid, f"rg --quiet -- {shlex.quote(pattern)} {shlex.quote(grep_dir)}")
            results.append(CheckResult(
                id=cid_short, points=points, passed=(r.returncode == 0),
                detail=f"pattern={pattern}",
            ))

        else:
            results.append(CheckResult(
                id=cid_short, points=points, passed=False,
                detail=f"unsupported rubric kind: {kind}",
            ))

    return results


# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------

def _expand_task_ids(task_ids: list[str]) -> list[str]:
    """Expand the literal `all` to every task id in bench.config.yaml. Preserves order
    and de-dupes."""
    if "all" not in task_ids:
        return list(dict.fromkeys(task_ids))
    cfg = REPO_ROOT / "bench.config.yaml"
    if not cfg.exists():
        raise SystemExit(f"`all` requested but {cfg} not found")
    data = yaml.safe_load(cfg.read_text()) or {}
    all_ids = [t["id"] for t in (data.get("tasks") or []) if t.get("id")]
    if not all_ids:
        raise SystemExit(f"no tasks listed in {cfg}")
    # Splice all_ids in where `all` appeared, preserving any other explicit ids.
    out: list[str] = []
    for t in task_ids:
        out.extend(all_ids if t == "all" else [t])
    return list(dict.fromkeys(out))


def agent_results_dir(agent_name: str, run_label: str | None) -> Path:
    """Where results for this (agent, run_label) live.

    No --run-label  → results/<agent>/                (back-compat default)
    --run-label NAME → results/<agent>/<NAME>/        (segregated per config)

    Use this for log_dir, rubric.json output, snapshots, and grades.csv so
    different runs (e.g. codex with two different models) don't overwrite
    each other.
    """
    base = RESULTS / agent_name
    return base / run_label if run_label else base


def run_one_task(task_id: str, agent: AgentSpec, args: argparse.Namespace) -> TaskResult:
    """Run the full eval pipeline for a single task in two phases:

      1. Agent phase: spin up a container mounted on a *sanitized* workspace
         (only the current task + harness + buildSrc, with tests/ and
         solution/ absent). The agent writes into submission/.
      2. Grader phase: copy the agent's submission back into the real repo,
         then spin up a fresh container mounted on the real repo to run the
         build sanity check and rubric.

    The two-phase split means the agent never sees grading code, sibling
    tasks, or stale build artifacts, while the grader still has full access
    to tests/ and solution/.
    """
    instruction_filename = "instruction_new.md" if args.new_instruction else "instruction.md"
    skill_src: Path | None = None
    if args.with_skill:
        skill_src = Path(args.with_skill).resolve()
        if not (skill_src / "SKILL.md").exists():
            raise SystemExit(f"--with-skill: {skill_src}/SKILL.md not found")
    docs_src: Path | None = None
    if args.with_docs:
        docs_src = Path(args.with_docs).resolve()
        if not docs_src.is_dir():
            raise SystemExit(f"--with-docs: {docs_src} is not a directory")
    task_dir = validate_task(task_id, instruction_filename)
    started = time.time()
    results_root = agent_results_dir(agent.name, args.run_label)
    log_dir = results_root / task_id
    log_dir.mkdir(parents=True, exist_ok=True)

    agent_ok = True
    build_check_ok = False
    checks: list[CheckResult] = []
    workspace: Path | None = None
    agent_cid: str | None = None
    grader_cid: str | None = None

    try:
        # -- Agent phase ---------------------------------------------------
        if not args.skip_agent:
            # Wipe stale thinking JSONLs from prior runs so analyze_tokens.py
            # always reflects only the latest run for this (agent, task). Full
            # per-run history still lives in _reports/grades.csv.
            stale = log_dir / (agent.thinking_dirname or f"{agent.name}_thinking")
            if stale.exists():
                shutil.rmtree(stale)

            workspace = build_agent_workspace(task_id, instruction_filename, skill_src, docs_src,
                                              no_skill_hint=args.no_skill_hint)
            # Deliberately do NOT mount the gradle JAR cache into the agent
            # container. Otherwise the agent can `javap` / `jar tf` Koog's
            # compiled bytecode in ~/.gradle/caches/.../ai.koog/...jar and
            # reverse-engineer the framework API, which leaks "free skills"
            # into the no-skills baseline. The agent isn't meant to compile
            # anyway — the grader phase does that with the cache.
            agent_cid = start_container(
                task_id, agent,
                mount_gradle_cache=False,
                with_api_key=True,
                mount_source=workspace,
                role="agent",
                skill_src=skill_src,
            )
            if args.no_web or args.web_allow_from_skill:
                block_external_web(agent_cid)
            try:
                agent_ok = run_agent(agent_cid, agent, task_id, log_dir,
                                     args.agent_timeout, skill_src=skill_src,
                                     no_web=args.no_web,
                                     reasoning=args.reasoning,
                                     docs_src=docs_src,
                                     no_skill_hint=args.no_skill_hint,
                                     web_allow_from_skill=args.web_allow_from_skill)
            finally:
                if not args.keep_container:
                    stop_container(agent_cid)
                else:
                    log(f"agent container kept running: {agent_cid}")
                    log(f"agent workspace kept at: {workspace}")

            copy_submission_back(workspace, task_id)

        # -- Grader phase --------------------------------------------------
        clean_task_build_dir(task_id)
        grader_cid = start_container(
            task_id, agent,
            mount_gradle_cache=not args.no_cache_mount,
            with_api_key=False,
            mount_source=REPO_ROOT,
            role="grader",
        )
        build_check_ok = build_sanity_check(grader_cid, task_id, log_dir)
        log("running rubric checks...")
        checks = run_rubric(grader_cid, task_id, task_dir, log_dir)

    finally:
        if grader_cid is not None:
            if not args.keep_container:
                stop_container(grader_cid)
            else:
                log(f"grader container kept running: {grader_cid}")
        # Clean up the sandbox workspace unless the user wants to inspect it.
        if workspace is not None and not args.keep_container:
            shutil.rmtree(workspace, ignore_errors=True)

    earned = sum(c.points for c in checks if c.passed)
    total  = sum(c.points for c in checks)
    status: Status = "scored_only" if args.skip_agent else ("ok" if agent_ok else "agent_failed")

    result = TaskResult(
        task=task_id, agent=agent.name, status=status,
        earned_points=earned, total_points=total,
        duration_sec=round(time.time() - started, 1),
        checks=checks,
    )

    out_json = results_root / f"{task_id}.rubric.json"
    out_json.parent.mkdir(parents=True, exist_ok=True)
    out_json.write_text(json.dumps(asdict(result), indent=2))

    print()
    print(f"=== {task_id} ({agent.name}) ===")
    for c in checks:
        mark = "OK " if c.passed else "FAIL"
        print(f"  [{mark}] {c.id:35s} {c.points} pt   {c.detail}")
    build_note = "" if build_check_ok else "   ⚠ build sanity check FAILED — setup bug?"
    print(f"  TOTAL: {earned}/{total}   status={status}   duration={result.duration_sec}s{build_note}")
    print(f"  rubric  → {out_json.relative_to(REPO_ROOT)}")

    snapshot_submission(task_id, agent.name, args.run_label)
    append_grades_csv(agent, result, args.run_label)
    return result


def main() -> int:
    ap = argparse.ArgumentParser(
        description="Run koog-bench evaluation for one or more tasks.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=("Examples:\n"
                "  scripts/eval.py 00-demo\n"
                "  scripts/eval.py 00-demo 01-payment-status\n"
                "  scripts/eval.py all --agent codex\n"),
    )
    ap.add_argument("task_id", nargs="+",
                    help="one or more task folder names (e.g. 00-demo), or the literal "
                         "`all` to expand to every task in bench.config.yaml")
    ap.add_argument("--agent", default="claude-code", choices=sorted(AGENTS.keys()),
                    help="coding agent to run (results land under results/<agent>/)")
    ap.add_argument("--skip-agent", action="store_true",
                    help="skip the agent run; score whatever is already in submission/")
    ap.add_argument("--keep-container", action="store_true",
                    help="don't stop the container at the end (only the LAST task's container is kept)")
    ap.add_argument("--no-cache-mount", action="store_true",
                    help="don't mount host gradle cache (slower but fully isolated)")
    ap.add_argument("--agent-timeout", type=int, default=900,
                    help="seconds to allow the agent to work on each task (default 900)")
    ap.add_argument("--no-web", action="store_true",
                    help="block the agent container from reaching common code-hosting "
                         "domains (github, gitlab, bitbucket, ...) and JVM dep mirrors "
                         "(maven central, jitpack, ...) by blackholing them in "
                         "/etc/hosts. The model API hostnames (api.openai.com, "
                         "api.anthropic.com) are NOT blocked, so the agent CLI keeps "
                         "working. Use this to prevent the agent from `git clone`ing "
                         "the framework's source as a no-skills bypass.")
    ap.add_argument("--web-allow-from-skill", action="store_true",
                    help="apply the same /etc/hosts blackhole as --no-web (github, "
                         "gitlab, maven mirrors, ...) BUT change the prompt hint so "
                         "the agent is told it may `curl`/`wget` URLs explicitly "
                         "named in its skill files or task instruction. Lets you "
                         "measure 'skill + the docs it points at' in isolation from "
                         "'skill + agent can also grep github / introspect maven "
                         "jars'. Mutually exclusive with --no-web.")
    ap.add_argument("--with-skill", default=None, metavar="PATH",
                    help="path to a skill folder (must contain SKILL.md) to install for "
                         "the agent run. The folder is copied into the sandbox at "
                         ".skill/<name>/ and bind-mounted at the agent's native skill "
                         "auto-discovery path (Claude: ~/.claude/skills/<name>/; codex: "
                         "~/.agents/skills/<name>/). Omit for the no-skill baseline.")
    ap.add_argument("--no-skill-hint", action="store_true",
                    help="when set together with --with-skill, do NOT append the "
                         "'Reference documentation … Read it before coding' line to "
                         "the instruction prompt, AND skip the workspace .skill/<name>/ "
                         "copy. The skill remains bind-mounted at the agent's native "
                         "auto-discovery path, so this measures whether the agent's CLI "
                         "discovers the skill on its own (Claude's matcher / codex's "
                         "skill loader) rather than because the prompt or workspace tree "
                         "advertises it. Ignored without --with-skill.")
    ap.add_argument("--with-docs", default=None, metavar="PATH",
                    help="path to a plain docs folder to copy into the sandbox. Unlike "
                         "--with-skill it requires no SKILL.md, performs no auto-discovery "
                         "bind-mount, and provides no CLI — the folder is just copied "
                         "into the workspace root under its own basename and a prompt "
                         "hint tells the agent where to find it. Use this for a 'docs-only' "
                         "comparison cell between the no-skill baseline and a full skill.")
    ap.add_argument("--reasoning", default="medium", choices=("low", "medium", "high"),
                    help="reasoning effort for agents that expose one (codex: "
                         "model_reasoning_effort). Default 'medium' matches the "
                         "OpenAI API default. 'low' cuts reasoning-output tokens "
                         "~3-4× per turn — biggest single cost lever for codex. "
                         "Ignored by claude-code and mini-swe-agent.")
    ap.add_argument("--new-instruction", action="store_true",
                    help="use instruction_new.md (richer/refactored variant) instead of "
                         "the default instruction.md. The chosen file is still copied into "
                         "the sandbox as instruction.md, so the agent's view is unchanged.")
    ap.add_argument("--run-label", default=None,
                    help="optional label to segregate results when running the same agent "
                         "with different configurations (e.g. different models). When set, "
                         "results land under results/<agent>/<run-label>/ instead of "
                         "overwriting the default results/<agent>/. Each label gets its own "
                         "_reports/grades.csv so configurations stay comparable.")
    args = ap.parse_args()

    if args.no_web and args.web_allow_from_skill:
        ap.error("--no-web and --web-allow-from-skill are mutually exclusive "
                 "(both manipulate the same /etc/hosts blackhole and prompt hint).")

    agent = AGENTS[args.agent]
    task_ids = _expand_task_ids(args.task_id)

    if not docker_image_exists(DOCKER_IMAGE):
        build_image()

    sweep_started = time.time()
    results: list[TaskResult] = []
    failed_to_run: list[tuple[str, str]] = []   # (task_id, exception_msg)

    for i, tid in enumerate(task_ids, 1):
        log(f"[{i}/{len(task_ids)}] starting task: {tid}")
        try:
            results.append(run_one_task(tid, agent, args))
        except SystemExit as e:
            # validate_task raises SystemExit on missing instruction/rubric.
            log(f"[error] task {tid} aborted: {e}")
            failed_to_run.append((tid, str(e)))
        except Exception as e:
            log(f"[error] task {tid} crashed: {e!r}")
            failed_to_run.append((tid, repr(e)))

    # Sweep summary (only when more than one task ran)
    if len(task_ids) > 1:
        print()
        print("=" * 70)
        print(f"SWEEP SUMMARY ({agent.name}, {len(task_ids)} tasks, "
              f"{round(time.time() - sweep_started, 1)}s total)")
        print("=" * 70)
        for r in results:
            mark = "PASS" if r.status in SUCCESS_STATUSES and r.earned_points == r.total_points else \
                   "PART" if r.earned_points > 0 else "FAIL"
            pct = round(100.0 * r.earned_points / r.total_points, 1) if r.total_points else 0.0
            print(f"  [{mark}] {r.task:<35s} {r.earned_points}/{r.total_points} ({pct}%)  status={r.status}")
        for tid, err in failed_to_run:
            print(f"  [SKIP] {tid:<35s} (could not run: {err[:80]})")
        total_earned = sum(r.earned_points for r in results)
        total_max    = sum(r.total_points for r in results)
        overall_pct  = round(100.0 * total_earned / total_max, 1) if total_max else 0.0
        print(f"  {'-' * 60}")
        print(f"  OVERALL: {total_earned}/{total_max} ({overall_pct}%)")

    return 0 if all(r.status in SUCCESS_STATUSES for r in results) and not failed_to_run else 1


def snapshot_submission(task_id: str, agent: str, run_label: str | None) -> None:
    """Copy the agent's submission tree + a unified diff vs golden into results/<agent>[/<run-label>]/<task>/."""
    sub_root  = TASKS_DIR / task_id / "submission"
    sol_root  = TASKS_DIR / task_id / "solution"
    results_root = agent_results_dir(agent, run_label)
    out_dir   = results_root / task_id / "submission"
    diff_path = results_root / task_id / "diff_vs_solution.diff"

    # Wipe any previous snapshot so we don't leave stale files mixed in.
    if out_dir.exists():
        shutil.rmtree(out_dir)
    out_dir.parent.mkdir(parents=True, exist_ok=True)

    files = sorted(p for p in sub_root.rglob("*") if p.is_file() and p.name != ".gitkeep")
    if not files:
        print(f"  submission empty: nothing copied to {out_dir.relative_to(REPO_ROOT)}")
        return

    out_dir.mkdir(parents=True, exist_ok=True)
    total_lines = 0
    for src in files:
        rel = src.relative_to(sub_root)
        dst = out_dir / rel
        dst.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(src, dst)
        try:
            total_lines += sum(1 for _ in src.open("r", encoding="utf-8", errors="replace"))
        except OSError:
            pass

    print(f"  code    → {out_dir.relative_to(REPO_ROOT)}/  ({len(files)} file(s), {total_lines} lines)")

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
            print(f"  diff    → {diff_path.relative_to(REPO_ROOT)}  ({n_lines} lines vs golden)")
        else:
            # Identical — leave a marker file so it's obvious.
            diff_path.write_text("# submission is identical to golden solution\n")
            print(f"  diff    → identical to golden solution")


def append_grades_csv(agent: AgentSpec, result: TaskResult, run_label: str | None) -> None:
    """Append one row per run to results/<agent>[/<run-label>]/_reports/grades.csv (cumulative log)."""
    reports_dir = agent_results_dir(agent.name, run_label) / "_reports"
    reports_dir.mkdir(parents=True, exist_ok=True)
    csv_path = reports_dir / "grades.csv"

    earned = result.earned_points
    total  = result.total_points
    pct    = round(100.0 * earned / total, 1) if total else 0.0

    # Per-check pass map: id → "1"/"0"
    check_map = {c.id: ("1" if c.passed else "0") for c in result.checks}

    small_model = next(
        (os.environ[k] for k in agent.small_model_envs if os.environ.get(k)),
        "",
    )

    # We keep a stable schema across rows (extra check ids appear as new columns
    # automatically by rewriting the file when the column set changes).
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

    print(f"  grades  → {csv_path.relative_to(REPO_ROOT)}  (appended row {len(existing_rows)+1})")


if __name__ == "__main__":
    sys.exit(main())
