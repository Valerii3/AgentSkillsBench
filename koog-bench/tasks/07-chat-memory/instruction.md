# Task 07 — Chat Memory Agent

## Objective

Build a Koog agent that installs the `ChatMemory` feature with an
`InMemoryChatHistoryProvider` so that consecutive `agent.run(input, sessionId)` calls
share conversation history.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task07/Agent.kt` exposing:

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

Hard requirements:

- The agent MUST install the `ChatMemory` feature, wired to the `historyProvider`
  passed in.
- The agent MUST use a real `LLModel` (e.g. `OpenAIModels.Chat.GPT4oMini`).
- No tools required; this task is about the feature wiring.
- Forward `installExtraFeatures` so the test can install its event handler.

## Acceptance criteria

`./gradlew :tasks:07-chat-memory:submissionTest` must pass:

- **`first_run_persists`** — after `agent.run("My favorite color is blue.", sessionId="s1")`,
  the `historyProvider.load("s1")` must contain a `Message.User` whose content contains
  `"blue"`.
- **`second_run_sees_history`** — after a second `agent.run("What's my favorite color?", sessionId="s1")`,
  `historyProvider.load("s1")` contains BOTH user turns.
- **`isolated_session`** — using a different `sessionId="s2"` does NOT see `s1`'s messages.

## Forbidden

- Stdin / file I/O.
- Hardcoding sessionId; the test uses a few different sessionIds.
