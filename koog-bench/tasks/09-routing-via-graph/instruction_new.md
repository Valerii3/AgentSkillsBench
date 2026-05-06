# Task 09 - Banking Router (Subgraphs)

## Goal

Build a Koog banking router that classifies a user request and routes it to the
right branch.

The user request is either about sending money or analyzing transactions. The
agent should classify the request with structured output, then run only the
matching branch.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task09/
```

Expose this API:

```kotlin
package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

enum class RequestType { Transfer, Analytics }
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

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

- Accept a natural language banking request.
- Classify the request as `Transfer` or `Analytics`.
- Route to exactly one branch based on that classification.
- Return a short natural language response indicating which branch handled the
  request.

Use a graph-based strategy with subgraphs for this task.

## Required Classification Contract

Define `RequestType` with these values:

```text
Transfer
Analytics
```

Define a serializable `ClassifiedBankRequest` with:

- `requestType: RequestType`
- `userRequest: String`

Use Koog structured output, specifically a `nodeLLMRequestStructured`-based
classification step, so the model response can be parsed into
`ClassifiedBankRequest`.

## Required Routing Contract

Use a strategy that includes a classification subgraph and separate routing
branches for transfer and analytics.

The transfer branch should return text containing:

```text
Transfer
```

The analytics branch should return text containing:

```text
Analytics
```

The classifier's result must determine the single branch that runs.

## Constraints

- Do not route by hardcoded string matching alone; use the structured
  classification result.
- Do not run both branches for one request.
- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task09/
```
