# Task 14 - Local MCP Tool Agent

## Goal

Build a Koog agent that can call tools exposed by a local MCP server process.

The benchmark starts the MCP server and passes its running `Process` to
`buildAgent`. The agent should wire that process into Koog's MCP tool registry
so the mocked LLM can call the MCP-published tool.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task14/
```

Expose this function:

```kotlin
package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent so
the benchmark can attach tracing and test features.

## Task Behavior

The agent should:

- Use the provided running MCP process.
- Discover tools from that process over stdio.
- Make the MCP tools available through the agent's tool registry.
- Return the mocked assistant answer after the MCP tool result is fed back to
  the model.

## Required MCP Contract

Use Koog's MCP integration with the provided process. All tools defined in this mcp.

## Constraints

- Do not spawn the MCP process yourself.
- Do not close or destroy `stdioMcpProcess` inside `buildAgent`.
- Do not bypass MCP transport with a local tool implementation.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin/stdout I/O except through the MCP transport.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task14/
```
