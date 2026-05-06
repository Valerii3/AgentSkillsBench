# Task 07 - Chat Memory Agent

## Goal

Build a Koog agent that remembers conversation history per session.

The user may call the same agent multiple times with a `sessionId`. Messages
from the same session should share history, while different sessions should stay
isolated.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task07/
```

Expose this function:

```kotlin
package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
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

- Accept normal chat messages from a user.
- Store user messages in the provided chat history provider.
- Preserve history across multiple `agent.run(input, sessionId)` calls with the
  same session ID.
- Keep different session IDs isolated from one another.
- Return a short natural language response.

No custom tools are required for this task. The task is about wiring Koog's chat
memory feature correctly.

## Required Memory Contract

Install Koog's `ChatMemory` feature and configure it to use the provided
`historyProvider`.

Do not hardcode a session ID. The benchmark calls the agent with different
session IDs and checks the provider directly.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task07/
```
