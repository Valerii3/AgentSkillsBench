---
name: koog-claude-skill
# Keep this description trigger-focused. Claude sees it before loading the body.
description: Build, review, or adapt JetBrains Koog AI agents in Kotlin or Java. Use for JVM/Kotlin Multiplatform agent setup, tool calling, agent template selection, Koog features such as tracing, memory, persistence, OpenTelemetry, MCP, and Java builder-style Koog APIs.
---

# Koog skill

Use this skill when the user wants to build, debug, review, or explain a Koog AI agent.

Koog is JetBrains’ open-source AI-agent framework for Kotlin and Java. It is JVM-first, supports idiomatic Kotlin DSLs and Java builder APIs, and Kotlin agents can target JVM, JS, WasmJS, Android, and iOS.

## Workflow

1. Choose the smallest suitable agent template using `references/agent-selection.md`.
2. Add tools only when the agent needs to call application code or external systems; use `references/tools.md`.
3. Add Koog features only when required for observability, memory, recovery, MCP, or production behavior; use `references/features.md`.
4. Generate Kotlin first unless the user asks for Java; use `references/examples.md` for copyable patterns.
5. Prefer current Koog docs/API names over memory. If imports or version-specific APIs matter, verify against the project’s dependencies or official docs.

## Default recommendation

Prefer **BASIC** unless the user clearly needs custom strategy logic, explicit graph/state-machine control, or planner/critic behavior.

## Output rules

- Keep generated examples minimal and runnable.
- Never invent API names when exact imports matter; mark uncertain imports with a comment and suggest checking the Koog version.
- For tools, prefer annotation-based `ToolSet` classes with `@Tool` and `@LLMDescription`/property descriptions.
- For production agents, mention iteration limits, error handling, observability, and secret handling.
