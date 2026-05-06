# Task 02 - Switch Controller Agent 

## Goal

Build a Koog agent that controls a simple stateful switch device.

The user will ask the agent to turn the switch on, turn it off, or report its
current state. The agent should use tools to interact with the switch and return
a natural language response.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task02/
```

Expose this API:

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

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent so
the benchmark can attach tracing and test features.

## Task Behavior

The agent should:

- Accept natural language input from a user.
- Decide whether the user wants to turn the switch on, turn it off, or read its
  state.
- Use a tool to perform the requested switch operation.
- Return a short natural language response.

The switch state must live in the provided `Switch` instance. Do not maintain a
separate hidden state that bypasses the injected switch object.

## Required Switch Contract

Define a public `Switch` class in package `koogbench.task02`.

It must support:

- `fun switch(on: Boolean)` - set the current state.
- `fun isOn(): Boolean` - return the current state.

A newly created switch may start in the off state.

## Required Tool Contract

Use Koog’s tool system to expose two tools.

The agent must expose a tool with this public Koog tool name:

```text
switch
```

This tool must accept one boolean argument named:

```text
state
```

Calling this tool should update the provided `Switch` instance. `state = true`
means the switch is on, and `state = false` means the switch is off.

The agent must also expose a tool with this public Koog tool name:

```text
switchState
```

Calling this tool should read the provided `Switch` instance and return text
that includes either `on` or `off`.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task02/
```
