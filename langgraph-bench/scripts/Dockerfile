# Sandbox image for langgraph-bench evaluation.
# Provides: Python 3.11 + pytest stack + Claude Code CLI + OpenAI Codex CLI.

FROM python:3.11-slim-bookworm

ARG NODE_MAJOR=20
ARG CLAUDE_CODE_VERSION=2.1.123

ENV DEBIAN_FRONTEND=noninteractive \
    PATH=/home/dev/.local/bin:/usr/local/bin:$PATH \
    PIP_DISABLE_PIP_VERSION_CHECK=1

RUN apt-get update && apt-get install -y --no-install-recommends \
        bash ca-certificates curl git gnupg jq ripgrep \
    && rm -rf /var/lib/apt/lists/*

RUN curl -fsSL "https://deb.nodesource.com/setup_${NODE_MAJOR}.x" | bash - \
    && apt-get install -y --no-install-recommends nodejs \
    && rm -rf /var/lib/apt/lists/* \
    && npm install -g @anthropic-ai/claude-code@${CLAUDE_CODE_VERSION} @openai/codex

RUN useradd -m -u 1000 -s /bin/bash dev
USER dev
WORKDIR /workspace

# Pre-create ~/.claude/{projects,skills} as `dev` so the read-only skill
# bind-mount at /home/dev/.claude/skills/<name> doesn't make Docker
# materialise the parent ~/.claude as root — which would block claude-code
# (running as dev) from writing its persistent session log under
# ~/.claude/projects/. Without this, skill runs lose the rich projects-dir
# JSONL and only the lean stream-json (`/tmp/claude.out`) survives, which
# under-counts output_tokens by roughly 100x.
RUN mkdir -p /home/dev/.claude/projects /home/dev/.claude/skills

# Pre-warm the pinned LangGraph stack used by the current tasks. Individual
# task requirements are still installed during grading so future pins win.
RUN python -m pip install --user \
        langgraph==1.1.10 \
        langchain-core==1.3.3 \
        "typing-extensions>=4.12.0" \
        "pytest>=8.0.0"

CMD ["/bin/bash"]
