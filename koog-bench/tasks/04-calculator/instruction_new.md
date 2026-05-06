# Task 04 - Calculator Agent

## Goal

Build a Koog agent that answers natural language arithmetic questions.

The user may ask for one calculation, a calculation that requires multiple
steps, or multiple independent calculations at the same time. The agent should
use calculator tools for the arithmetic and return a natural language answer.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task04/
```

Expose this function:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.

## Task Behavior

The agent should:

- Accept natural language math questions from a user.
- Decide which arithmetic operation or operations are needed.
- Use tools to perform arithmetic instead of calculating directly in the final
  text response.

Use a graph-based strategy for the agent flow. The strategy must support:
- one tool call
- sequential dependent tool calls
- multiple independent tool calls from one LLM step
- parallel execution of those independent tool calls

## Required Tool Contract

Expose calculator tools with these public Koog tool names:

```text
plus
minus
multiply
divide
```

Each tool must accept two numeric arguments named:

```text
a
b
```

Use `Float`-compatible arguments and return the arithmetic result as text:

- `plus(a, b)` -> addition.
- `minus(a, b)` -> subtraction.
- `multiply(a, b)` -> multiplication.
- `divide(a, b)` -> division.

For example, `plus(10f, 20f)` should return text containing `30.0`.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task04/
```
