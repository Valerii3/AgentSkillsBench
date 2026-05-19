# Sandbox image for koog-bench evaluation.
# Provides: JDK 17 + Gradle 8.10 + Node 20 + Claude Code CLI + OpenAI Codex CLI
# The koog-bench repo is mounted at /workspace at runtime.

FROM eclipse-temurin:17-jdk-jammy

ARG GRADLE_VERSION=8.10
ARG NODE_MAJOR=20
ARG CLAUDE_CODE_VERSION=2.1.123
ARG CODEX_VERSION=0.129.0

ENV DEBIAN_FRONTEND=noninteractive \
    GRADLE_HOME=/opt/gradle \
    PATH=/opt/gradle/bin:/usr/local/bin:$PATH \
    GRADLE_USER_HOME=/home/dev/.gradle

RUN apt-get update && apt-get install -y --no-install-recommends \
        curl ca-certificates git unzip ripgrep jq python3 python3-pip \
        build-essential \
    && rm -rf /var/lib/apt/lists/*

# Gradle
RUN curl -fsSL "https://services.gradle.org/distributions/gradle-${GRADLE_VERSION}-bin.zip" -o /tmp/gradle.zip \
 && unzip -q /tmp/gradle.zip -d /opt \
 && mv "/opt/gradle-${GRADLE_VERSION}" /opt/gradle \
 && rm /tmp/gradle.zip

# Node + agent CLIs (Claude Code, OpenAI Codex) + koog-gen-cli pre-installed
# so the koog skill can invoke `koog-gen-cli` directly without an `npx` install
# prompt (which hangs in non-TTY exec) and without needing the npm registry at
# run time (compatible with `--no-web`).
RUN curl -fsSL "https://deb.nodesource.com/setup_${NODE_MAJOR}.x" | bash - \
 && apt-get install -y --no-install-recommends nodejs \
 && rm -rf /var/lib/apt/lists/* \
 && npm install -g @anthropic-ai/claude-code@${CLAUDE_CODE_VERSION} @openai/codex@${CODEX_VERSION} koog-gen-cli@latest

# mini-swe-agent (LiteLLM-backed minimal SWE agent — provides the `mini` CLI)
RUN pip3 install --no-cache-dir mini-swe-agent

# Non-root dev user (matches old SWE-Skills-Bench convention)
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

# Pre-warm gradle wrapper download path so first run is faster (best-effort)
RUN gradle --version >/dev/null 2>&1 || true

CMD ["/bin/bash"]
