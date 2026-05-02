# Task 14 — Local MCP Tool Agent

## Objective

Build a Koog agent that can call tools exposed by an MCP server running as a
separate OS process. The MCP server speaks the protocol over its standard input
and output streams. The tests start the server process and pass a live `Process`
handle to your agent — your job is to wire that process's tools into the agent's
tool registry so the mocked LLM can invoke them.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task14/Agent.kt` exposing exactly:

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

`installExtraFeatures` must be invoked inside the agent builder so the harness can
attach its own observers (testing feature, event handler).

## Behavioral requirements

1. **Wire the stdio transport.** `stdioMcpProcess` is already running and speaks
   MCP (JSON-RPC 2.0) over its standard streams. Discover the tools it publishes
   and make them callable from the agent.

2. **The MCP-published tools are visible to the LLM via the agent's tool
   registry.** The mocked executor will request a tool by name; the agent must
   route that call through the MCP transport rather than through any local
   reimplementation.

3. **Agent runs end-to-end with the mocked executor.** Use a concrete model value
   such as `OpenAIModels.Chat.GPT4oMini`. The mocked LLM produces the tool call
   and the final assistant text; the agent returns that text as a `String`.

## Acceptance criteria

`./gradlew :tasks:14-mcp-local-tool:submissionTest` must pass:

- The mocked LLM's request to call an MCP-provided tool reaches the running
  process and a tool invocation is recorded by the test's `EventHandler`.
- The agent returns the mocked assistant text reflecting the MCP tool's result.

## Forbidden

- Spawning the MCP process yourself inside `buildAgent`. The process is supplied
  by the test and must be reused as-is.
- Implementing the published tool(s) as ordinary Koog tools (e.g., a local
  `SimpleTool`) and bypassing the MCP transport.
- Closing or destroying `stdioMcpProcess` from inside `buildAgent`.
- File, network, or stdin/stdout I/O outside the MCP transport itself.
