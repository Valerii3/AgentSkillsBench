"""Agent registry: how to invoke each supported coding-agent CLI.

Each entry tells the harness how to (a) authenticate, (b) invoke the CLI
non-interactively, and (c) collect transcripts for diagnostics.

`build_run_cmd(quoted_instruction, reasoning_effort)` returns the inner shell
pipeline that runs inside `docker exec ... bash -lc ...`. Keep it side-effect
free except for piping output to /tmp/<agent>.out for snapshotting.
`reasoning_effort` is one of "low"/"medium"/"high"; agents that don't expose
a reasoning knob (claude-code, mini-swe-agent) ignore it.

If a CLI changes flags between versions, edit the matching entry — that's the
only place per-agent invocation lives.
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Callable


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
    # auto-discovery mechanism, and we fall back to mentioning the in-workspace
    # skill path in the instruction prefix.
    skill_install_path: str = ""
    # Caller passes the already-quoted instruction string and the reasoning
    # effort (low/medium/high). Agents without a reasoning knob ignore the
    # second arg.
    build_run_cmd: "Callable[[str, str], str]" = None  # type: ignore[assignment]


def _build_workspace_path_marker() -> str:
    """Placeholder for the per-framework workspace path.

    Each adapter passes its own workspace_path into `build_run_cmd` via the
    runner; the agents themselves don't know which bench they're in.
    """
    return "${WORKSPACE_PATH}"


def _make_agents(workspace_path: str) -> dict[str, AgentSpec]:
    """Build the agent registry pinned to a specific container workspace path.

    The build_run_cmd lambdas need to `cd` into the workspace before launching
    the agent CLI, so the workspace path has to be baked in. The adapter calls
    this once at start-up.
    """
    return {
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
                f"cd {workspace_path} && CI=true claude {quoted} "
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
            # `-c model_verbosity=medium` overrides the CLI default of `low`, which
            # gpt-5.2-codex rejects (only accepts `medium`). Other models accept
            # `medium` too, so this is a safe default.
            # `-c model_reasoning_effort=<effort>` is plumbed from --reasoning at
            # CLI level (default medium). Lower values cut reasoning-output tokens
            # ~3-4× per turn, which is the dominant cost driver for reasoning models.
            build_run_cmd=lambda quoted, reasoning: (
                f'cd {workspace_path} && '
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
                f'set -o pipefail; cd {workspace_path} && '
                f'MSWEA_CONFIGURED=true mini -y --exit-immediately '
                f'-m "$MSWEA_MODEL_NAME" '
                f'-o /tmp/mini-trajectory.json '
                f'-t {quoted} 2>&1 | tee /tmp/mini.out'
            ),
        ),
    }
