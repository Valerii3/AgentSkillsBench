# Task 10 - Banking Router (Agents As Tools)

## Goal

Build a Koog banking router that delegates user requests to specialized
sub-agents exposed as tools.

The user request is either about sending money or analyzing transactions. The
top-level agent should choose the correct agent-tool and return a natural
language response.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task10/
```

Expose this function:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned top-level
agent so the benchmark can attach tracing and test features.

## Task Behavior

The agent should:

- Accept a natural language banking request.
- Decide whether the request belongs to money transfer or transaction analytics.
- Delegate the request to the matching sub-agent through an agent-tool.
- Return a short natural language response.

Use Koog's agents-as-tools pattern for this task.

## Required Agent-Tool Contract

Create specialized sub-agents using the same provided `executor`.

Expose the transfer sub-agent as a tool with this public Koog tool name:

```text
transferMoney
```

Expose the analytics sub-agent as a tool with this public Koog tool name:

```text
analyzeTransactions
```

Use Koog's `createAgentTool` API to register these sub-agents as tools on the
top-level router agent.
The agent-tool input should be compatible with a single string request.

## Constraints

- Do not implement routing only as a final text answer without calling an
  agent-tool.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task10/
```
