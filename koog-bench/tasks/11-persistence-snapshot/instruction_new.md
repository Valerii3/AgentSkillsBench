# Task 11 - Persistence Snapshot Agent

## Goal

Build a Koog agent that stores execution checkpoints using the provided
persistence storage.

The agent should be checkpointable across runs with different session IDs. A
completed run should leave persisted checkpoints in the supplied storage and
finish with a tombstone checkpoint.

## Entry Point

Create Kotlin source under:

```text
submission/src/main/kotlin/koogbench/task11/
```

Expose this function:

```kotlin
package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

Return a working `AIAgent<String, String>`.

The provided `executor` must be used for model interaction. Do not create your
own executor and do not call an external LLM API while constructing the agent.

The `installExtraFeatures` callback must be installed on the returned agent.

## Task Behavior

The agent should:

- Accept a string input.
- Run through a graph-based strategy with checkpointable execution.
- Return a string that includes the original input.
- Persist checkpoints under the session ID used for `agent.run(...)`.
- Keep checkpoint data isolated between different session IDs.

The strategy may be deterministic and does not need to call the LLM.

## Required Persistence Contract

Install Koog's `Persistence` feature and configure it to use the provided
`storage` argument.

## Constraints

- Do not call external APIs.
- Do not read environment variables.
- Do not use file I/O.
- Do not use stdin or console prompts.
- Do not ignore the session ID passed to `agent.run`.
- Keep all task code under the allowed submission package.

## Allowed Changes

You may only modify or add files under:

```text
submission/src/main/kotlin/koogbench/task11/
```
