# Task 01 — Payment Status Lookup Agent

## Objective

Build a Koog agent that answers user questions about payment status by calling a single
tool that looks up a transaction by its ID.

## Required entry point

Create the file `submission/src/main/kotlin/koogbench/task01/Agent.kt` exposing:

```kotlin
package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

The `installExtraFeatures` parameter is what the test harness uses to inject its
event handler — your implementation MUST forward it to the agent's `install` block,
e.g.:

```kotlin
return AIAgent(
    promptExecutor = executor,
    /* … */,
) {
    // your own features (if any)
    installExtraFeatures()
}
```

Hard requirements:

- `buildAgent` MUST NOT call any real LLM API. It only constructs and returns the agent.
- The agent MUST register a tool whose Koog tool **name is `"payment_status"`**.
- The tool MUST accept a single string argument named `transactionId` (`@Serializable data class Args(val transactionId: String)`).
- The tool implementation MUST return:
  - `"Current state of the payment is: <status>"` (or any string containing the status word) for known IDs.
  - A string containing the literal substring `"Cannot find"` for unknown IDs.
- The agent MUST use a `ToolRegistry`.
- Use `OpenAIModels.Chat.GPT4oMini` (or any real `LLModel`) so the config validates;
  the mock executor short-circuits any actual LLM call.

## Tool semantics

Static dataset:

| transactionId | status   |
|---------------|----------|
| T1001         | Paid     |
| T1002         | Unpaid   |
| T1003         | Paid     |
| T1004         | Paid     |
| T1005         | Pending  |

## Acceptance criteria

- `./gradlew :tasks:01-payment-status:compileSubmissionKotlin` succeeds.
- `./gradlew :tasks:01-payment-status:submissionTest` passes:
  - The agent calls `payment_status` with `transactionId=T1001` and returns a string containing `Paid`.
  - The agent calls `payment_status` with an unknown ID and returns a string containing `Cannot find`.

## Forbidden

- Hardcoding the answer in the agent's response without calling the tool.
- Reading `OPENAI_API_KEY` or other env vars; the executor parameter is the ONLY allowed source.
- Any stdin / file I/O.

## Files you may add

- `submission/src/main/kotlin/koogbench/task01/*.kt`

DO NOT modify anything outside `submission/src/main/kotlin/koogbench/task01/`.
