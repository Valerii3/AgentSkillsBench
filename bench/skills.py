"""Three-channel skill injection.

A skill (`--with-skill PATH`) can reach the agent through three independent
channels. The runner activates them as follows:

  1. Workspace copy at `<workspace>/.skill/<skill-name>/`
     — copied by the adapter's `build_agent_workspace` unless --no-skill-hint.
  2. Native auto-discovery bind-mount at the agent's `skill_install_path`
     (e.g. `/home/dev/.claude/skills/<name>/` for Claude Code).
     — set up by start_container whenever skill_src is provided AND the agent
       has a non-empty skill_install_path.
  3. Prompt hint appended to the instruction text, pointing at channel (1).
     — added by the runner unless --no-skill-hint.

`--no-skill-hint` disables channels (1) and (3). Channel (2) stays active,
letting us measure whether the agent's CLI discovers the skill on its own.

`--with-docs` is a separate fourth channel: a plain folder copied into the
workspace and surfaced only via a prompt hint. No SKILL.md required, no
auto-discovery, no CLI hook — purely "read these docs."
"""
from __future__ import annotations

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
    "fetch framework jars/sources from package mirrors. The model API is "
    "available.\n"
)


def render_skill_hint(workspace_path: str, skill_name: str) -> str:
    """Channel-3 prompt-hint string. Points at the workspace copy (channel 1)."""
    return SKILL_HINT_TEMPLATE.format(
        skill_path=f"{workspace_path}/.skill/{skill_name}"
    )


def render_docs_hint(workspace_path: str, docs_name: str) -> str:
    return DOCS_HINT_TEMPLATE.format(docs_path=f"{workspace_path}/{docs_name}")


def pick_network_hint(no_web: bool, web_allow_from_skill: bool) -> str:
    """Caller guarantees the two flags are mutually exclusive."""
    if no_web:
        return NO_WEB_HINT
    if web_allow_from_skill:
        return WEB_FROM_SKILL_HINT
    return ""