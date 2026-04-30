# Task 02 — Switch Controller Agent

## Objective

Build a Koog agent that controls a stateful `Switch` device. The agent has two tools:
one to change the switch state, one to read it.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task02/Agent.kt` exposing:

```kotlin
package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    fun switch(on: Boolean)
    fun isOn(): Boolean
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Hard requirements:

- Define a public `class Switch` in package `koogbench.task02` with at least:
  - `fun switch(on: Boolean)` — sets internal state.
  - `fun isOn(): Boolean` — reads internal state.
- Register two tools using `ToolSet` + `@Tool`/`@LLMDescription`:
  - Tool name **`switch`** with one boolean argument **`state`** — calls `switch.switch(state)` and returns a confirmation string.
  - Tool name **`switchState`** with one boolean argument (any name) — returns a string of the form `"Switch is on"` or `"Switch is off"` based on `switch.isOn()`.
- The agent MUST construct its `ToolRegistry` from `SwitchTools(switch).asTools()`.
- Forward `installExtraFeatures` to the agent.

## Acceptance criteria

`./gradlew :tasks:02-switch:submissionTest` must pass:

1. **`turn on` request** — agent calls `switch` with `state=true`, the injected `Switch.isOn()` returns `true`.
2. **`turn off` request** — agent calls `switch` with `state=false`.
3. **`current state` request** — agent calls `switchState` and returns a string containing `on` or `off`.

## Forbidden

- Maintaining state inside the tool class instead of delegating to the injected `Switch`.
- Stdin / file I/O.
