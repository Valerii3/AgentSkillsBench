---
name: koog-claude-skill-3
description: Build, review, or adapt JetBrains Koog AI agents in Kotlin or Java. Use for Koog agent template selection, Kotlin DSL or Java builder APIs, tools, tracing, memory, persistence, OpenTelemetry, MCP, JVM and Kotlin Multiplatform agent projects. Provides a CLI (koog-gen-cli) to scaffold the canonical Agent.kt non-interactively.
---

# Koog skill

Use this skill when the user wants to create, modify, debug, or explain a JetBrains Koog AI agent. Targets Koog **0.8.0**.

## Workflow

1. **Decide what to build** using the Agents / Tools / Features sections below — pick the smallest shape that fits the request.
2. **Scaffold a starter `Agent.kt`** with `npx koog-gen-cli` (see the section below). This gives you the canonical structure with the right imports and template wiring.
3. **Modify** the scaffolded file using the relevant reference files in `references/` for any per-shape, tool, or feature details.

If the user already has an `Agent.kt`, skip step 2 and go straight to step 3.

## How to read this skill

This file is the routing index. **Do not bulk-load the `references/` folder.** Open a reference file *only when* the request actually maps to it:

- Pick **one** agent file from the table below — the one matching the user's request. Skip the others.
- Open `references/tools.md` only if the agent needs tools. Open `references/mcp.md` only if tools come from an MCP server.
- Open a feature file only if that exact feature was requested or is clearly required (e.g. user says "trace it" → `tracing.md`; otherwise leave it).
- If a request is fully answered by SKILL.md alone, don't open any reference file.
- Don't read the same file twice. Don't speculatively pre-load files "in case they're useful".

## Scaffold with `npx koog-gen-cli`

Use the generator CLI to produce the initial `Agent.kt` instead of hand-typing imports and boilerplate.

### 1. Discover valid flag values

```bash
npx koog-gen-cli@latest --help
```

The CLI fetches `/api/options` and prints the live catalog:

- **Agent template ids** (e.g. `BASIC`, `FUNCTIONAL`, `GRAPH`, `PLANNER_SIMPLE`, `PLANNER_CRITIC`)
- **Provider ids** (e.g. `OPENAI`, `OLLAMA`) and the env vars they need
- **Tool ids** for `--tools` (comma-separated in non-interactive mode)
- **Feature ids** for `--features` (comma-separated; **only** meaningful for `BASIC`)

Treat the CLI's output as the source of truth for flag values. If the command fails, retry once.

### 2. Generate non-interactively

```bash
npx koog-gen-cli@latest \
  --artifact <gradle.id.like.com.example.app> \
  --agent <AGENT_ID> \
  --provider <PROVIDER_ID> \
  [--tools TOOL1,TOOL2] \
  [--features FEAT1,FEAT2] \
  [--output Agent.kt] \
  --force
```

- `-o` / `--output` defaults to `./Agent.kt`.
- `--force` is required to overwrite an existing file.
- Omit `--tools` / `--features` when the template doesn't accept them.

### Generator rules (important)

- **Tools** are accepted only by `BASIC`, `FUNCTIONAL`, and `GRAPH`. Do **not** pass `--tools` for planners.
- **Features** are accepted only by `BASIC`. Do **not** pass `--features` for `FUNCTIONAL`, `GRAPH`, or planner templates.

After the file is generated, open the matching reference file from below to customise it.

## Agents — choose one

Pick the smallest shape that fits the request. Read **only** the matching row's file.

| Template | When to use | Read next |
|---|---|---|
| **BASIC** | Default. Standard `AIAgent` with optional tools and features. | [references/basic.md](references/basic.md) |
| **FUNCTIONAL** | Custom flow via `functionalStrategy`; ordered steps, branching, per-step prompts. | [references/functional.md](references/functional.md) |
| **GRAPH** | Explicit nodes/edges, tool loops, state-machine behavior, checkpoint/resume. | [references/graph.md](references/graph.md) |
| **PLANNER** | Plan-first agents (simple plan, or plan+critic). | [references/planner.md](references/planner.md) |

Default to **BASIC** unless the user clearly asks for custom strategy logic, graph control, or planner behavior.

## Tools

Tools are either **regular tools** (always annotation-based with `@Tool`, `@LLMDescription`, and a `ToolSet` class) or **MCP tools** (registered via `McpToolRegistryProvider`).

Open these files only if the agent needs tools:

- Annotation-based `ToolSet` pattern: [references/tools.md](references/tools.md)
- MCP-provided tools: [references/mcp.md](references/mcp.md) — only when tools come from an MCP server

## Features

Install only the features the user explicitly needs. Open the corresponding file only when that feature is part of the request:

- [references/tracing.md](references/tracing.md) — debug runs, prompts, tool calls
- [references/memory.md](references/memory.md) — chat history or long-term memory across runs
- [references/persistence.md](references/persistence.md) — checkpoint/restore long-running workflows
- [references/opentelemetry.md](references/opentelemetry.md) — production spans, traces, metrics
- [references/mcp.md](references/mcp.md) — tools from MCP servers
- [references/event-hooks.md](references/event-hooks.md) — lifecycle callbacks for monitoring/policy

If the user didn't ask for a feature and the task doesn't need it, do not open the file and do not install the feature.

## Troubleshooting

If the agent fails to compile, resolve, or run, review that dependencies are added correctly:

- Check `build.gradle(.kts)` includes the umbrella module `ai.koog:koog-agents:0.8.0`.
- Add common dependencies for the features used (e.g. memory, tracing, OpenTelemetry, MCP) — these may live in separate sub-modules outside the umbrella.
- Confirm the Koog version is **0.8.0**; mixing versions across `koog-agents`, `koog-ktor`, and feature modules causes runtime errors.
- If `npx koog-gen-cli` fails: retry once; verify network access; check the generator rules above (no `--tools` for planners; `--features` only for `BASIC`).
