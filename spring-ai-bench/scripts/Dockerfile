# Sandbox image for spring-ai-bench evaluation.
# Provides: JDK 17 + Maven + Claude Code CLI + OpenAI Codex CLI.

FROM eclipse-temurin:17-jdk-jammy

ARG NODE_MAJOR=20
ARG CLAUDE_CODE_VERSION=2.1.123

ENV DEBIAN_FRONTEND=noninteractive \
    JAVA_HOME=/opt/java/openjdk \
    MAVEN_OPTS="-Dmaven.repo.local=/home/dev/.m2/repository" \
    PATH=/opt/java/openjdk/bin:/usr/local/bin:$PATH

RUN apt-get update && apt-get install -y --no-install-recommends \
        bash ca-certificates curl git jq maven ripgrep \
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
# materialize the parent ~/.claude as root — which would block claude-code
# (running as dev) from writing its persistent session log under
# ~/.claude/projects/. Without this, skill runs lose the rich projects-dir
# JSONL and only the lean stream-json (`/tmp/claude.out`) survives.
RUN mkdir -p /home/dev/.claude/projects /home/dev/.claude/skills

RUN mvn --version >/dev/null 2>&1 || true

CMD ["/bin/bash"]
