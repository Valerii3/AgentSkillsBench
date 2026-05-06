# Task 01 - Payment Status Lookup Agent (Hard Mode)

## Goal

Build a Koog agent that answers natural language questions about payment status.

The user will ask about a transaction ID, and the agent should return a natural
language answer containing the matching payment status.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task01/
```

Expose this function:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent so
the benchmark can attach tracing and test features.

## Task Behavior

The agent should:

- Accept natural language input from a user.
- Identify the transaction ID mentioned in the request.
- Look up the payment status for that transaction.
- Return a natural language response that includes the status.

The status lookup must be performed through a Koog tool. Do not bypass the tool
by hardcoding final answers directly in the agent response.

## Required Tool Contract

The tool must have this public Koog tool name:

```text
payment_status
```

The tool must accept one string argument named:

```text
transactionId
```

## Payment Data

Use this static dataset:

| transactionId | status  |
| ------------- | ------- |
| T1001         | Paid    |
| T1002         | Unpaid  |
| T1003         | Paid    |
| T1004         | Paid    |
| T1005         | Pending |

If the transaction ID exists, the response should include the correct status.

If the transaction ID is unknown, the response should include:

```text
Cannot find
```

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task01/
```
