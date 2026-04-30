# Task 04 — Calculator Agent

## Objective

Build a Koog agent with four arithmetic tools (`plus`, `minus`, `multiply`, `divide`)
and a graph strategy that supports **multiple parallel tool calls** in one LLM step.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task04/Agent.kt` exposing:

```kotlin
package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Hard requirements:

- Define a `ToolSet` class `CalculatorTools` with four `@Tool` methods:
  - `plus(a: Float, b: Float): String` — returns `(a + b).toString()`.
  - `minus(a: Float, b: Float): String` — returns `(a - b).toString()`.
  - `multiply(a: Float, b: Float): String` — returns `(a * b).toString()`.
  - `divide(a: Float, b: Float): String` — returns `(a / b).toString()`.
- Use a graph strategy that supports parallel tool execution
  (`nodeLLMRequestMultiple`, `nodeExecuteMultipleTools(parallelTools = true)`,
  `nodeLLMSendMultipleToolResults`).
- Register `CalculatorTools().asTools()` in a `ToolRegistry`.

## Acceptance criteria

`./gradlew :tasks:04-calculator:submissionTest` must pass:

- **Single tool call**: `"What is 7 plus 5?"` → calls `plus(7, 5)` and returns `12`.
- **Sequential calls**: `"What is (10 + 20) * 2?"` → calls `plus` then `multiply`, final answer contains `60`.
- **Parallel calls**: `"Compute both (3+4) and (8-2) at the same time"` → in one LLM step issues both `plus(3,4)` and `minus(8,2)` (test asserts both tool calls happen before the final answer is delivered).

## Forbidden

- Doing arithmetic inside the agent's text response without going through tools.
- Stdin / file I/O.
