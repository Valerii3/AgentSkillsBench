# Task 06 - Money Transfer Agent

## Goal

Build a Koog banking agent that can help a user inspect their balance and send
money to a known recipient.

The user may ask for their balance or request a transfer. The agent should use
banking tools for these operations and return a natural language response.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task06/
```

Expose this API:

```kotlin
package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    fun record(t: SentTransfer)
    fun all(): List<SentTransfer>
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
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

- Accept natural language banking requests from a user.
- Use tools to look up the balance and send money.
- Record successful transfers in the provided `TransferLog`.
- Return a short natural language response containing the result.

Transfers must be non-interactive. Do not ask for console confirmation or wait
for stdin.

## Required Data Contract

Define `SentTransfer` and `TransferLog` in package `koogbench.task06`.

`TransferLog` must store transfers recorded during a run:

- `fun record(t: SentTransfer)` - append a sent transfer.
- `fun all(): List<SentTransfer>` - return the recorded transfers.

Use this recipient dataset for transfer validation:

| id  | name    | surname  | phone           |
| --- | ------- | -------- | --------------- |
| 100 | Alice   | Smith    | +1 415 555 1234 |

Unknown recipient IDs, such as `999`, must be rejected.

## Required Tool Contract

Expose banking tools with these public Koog tool names:

```text
getBalance
sendMoney
```

The tools must support these arguments:

- `getBalance(userId: Int)`
- `sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String)`

`getBalance` should return text containing `200`.

`sendMoney` must validate the recipient ID against the recipient dataset. For a
known recipient, it should record `SentTransfer(senderId, amount, recipientId,
purpose)` in the provided `TransferLog` and return a success message. For an
unknown recipient, it should return text containing:

```text
Invalid recipient
```

and must not record a transfer.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Do not call `readln`.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task06/
```
