# Task 00 — Hello, Koog (smoke-test demo)

The simplest possible Koog agent. Use this task to verify that:

- the eval pipeline can copy your code into `submission/`,
- the agent harness can run, and
- the candidate understood the basic `buildAgent(executor, …)` contract.

## Objective

Build a Koog agent with **no tools**. When run, it just returns whatever the LLM says.

## Required entry point

Create the file `submission/src/main/kotlin/koogbench/task00/Agent.kt`:

```kotlin
package koogbench.task00

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Hard requirements:

- Use the simple `AIAgent(promptExecutor, llmModel, systemPrompt, …) { … }` constructor.
- Use `OpenAIModels.Chat.GPT4oMini` as the model (the executor is mocked, so no real
  API call happens — but Koog needs a real `LLModel` reference to validate the config).
- The system prompt may be anything non-empty.
- **No tools.** Do not register a `ToolRegistry`.
- The trailing lambda passed to `AIAgent { … }` MUST call `installExtraFeatures()` so
  the test harness can install its event handler.

## Acceptance criteria

`./gradlew :tasks:00-demo:submissionTest` must pass:

- `agent.run("anything")` returns a string containing `"hello"` (the mock LLM is
  scripted to answer `"hello, world"`).

## Forbidden

- Hard-coding `"hello"` in the candidate's code without going through the executor.
- Reading `OPENAI_API_KEY` or any env var.
- `readln`, file I/O.

## Files you may add

- `submission/src/main/kotlin/koogbench/task00/*.kt`
