# Task 10 — Banking Router (agents-as-tools)

## Objective

Build a Koog banking agent that classifies the user's request as either a money
**transfer** or a transaction **analytics** question, then delegates to a specialized
sub-agent for that domain. Solve this with the **agents-as-tools** pattern: a top-level
"classifier" agent has a tool registry containing two nested `AIAgentService`s exposed as
tools via `createAgentTool(...)`. The classifier picks which nested agent to invoke; each
nested agent owns its own toolset for its domain.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task10/Agent.kt` exposing:

```kotlin
package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

## Required structure

- Two `AIAgentService<String, String>` instances built with the **same** `executor`:
  - `transferAgentService` — has its own `ToolRegistry` with at least one transfer-related
    tool. Its system prompt mentions transfers.
  - `analysisAgentService` — has its own registry with at least one analytics tool.
- A top-level `classifierAgent: AIAgent<String, String>` whose `ToolRegistry` registers:
  - `transferAgentService.createAgentTool(agentName = "transferMoney", agentDescription = "...", inputDescription = "...")`
  - `analysisAgentService.createAgentTool(agentName = "analyzeTransactions", agentDescription = "...", inputDescription = "...")`
- Return the `classifierAgent`.

## Acceptance criteria

`./gradlew :tasks:10-routing-via-agents-as-tools:submissionTest` must pass:

- **`route_to_transfer_agent_tool`** — input `"Send 25 EUR to Daniel"` → mock executor
  fires the `transferMoney` agent tool. The trace records `transferMoney` as a tool call.
- **`route_to_analytics_agent_tool`** — input `"How much did I spend on restaurants?"`
  → trace records `analyzeTransactions`.

## Forbidden

- Implementing routing as a giant if/else inside the agent's text response.
- Stdin / file I/O.
