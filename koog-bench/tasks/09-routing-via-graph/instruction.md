# Task 09 — Banking Router (subgraphs)

## Objective

Build a Koog banking agent that **classifies** the user request as either `Transfer`
or `Analytics`, then routes to the appropriate subgraph. The classification is done
with structured output; each branch handles its own tool subset.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task09/Agent.kt` exposing:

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

## Required structure

- `RequestType` enum with `Transfer`, `Analytics`.
- `ClassifiedBankRequest` data class as above (must be `@Serializable` with
  `@LLMDescription`s — the structured-output node needs them).
- A `strategy<String, String>("banking-router")` containing:
  - A subgraph `classifyRequest` using `nodeLLMRequestStructured<ClassifiedBankRequest>(...)`
    that produces a `ClassifiedBankRequest`.
  - Two terminal subgraphs `transferMoney` and `transactionAnalysis`. Each one MUST
    have at least one tool (any names) registered in its tool list. Their final
    output should be a string indicating which branch ran (e.g. `"Transfer done"` or
    `"Analytics done"`).
  - Edges: `nodeStart → classifyRequest → transferMoney` if `requestType == Transfer`,
    else → `transactionAnalysis`. Both terminal nodes → `nodeFinish`.

## Acceptance criteria

`./gradlew :tasks:09-routing-via-graph:submissionTest` must pass:

- **`route_transfer`** — input `"Send 25 EUR to Daniel"` → mock structured response
  `{requestType: Transfer, ...}` → final output contains `Transfer`.
- **`route_analytics`** — input `"How much did I spend on restaurants?"` → mock
  structured response `{requestType: Analytics, ...}` → final output contains `Analytics`.

## Forbidden

- Doing both branches; the classifier's verdict must determine the single branch run.
- Stdin / file I/O.
