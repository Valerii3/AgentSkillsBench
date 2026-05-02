# Task 11 — Persistence Snapshot Agent

## Objective

Build a Koog graph agent that installs the `Persistence` feature and stores checkpoints in
the storage provider passed by the test. The task checks that the agent is checkpointable,
finishes with a tombstone checkpoint, and keeps checkpoint data isolated by session id.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task11/Agent.kt` exposing:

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

## Strategy

Use a named graph strategy such as `strategy<String, String>("snapshot-demo")` with at
least two explicit nodes before `nodeFinish`. The nodes may be deterministic and do not
need to call the LLM. For example:

1. `prepareCheckpointedValue` transforms the input into an intermediate string.
2. `finishCheckpointedValue` transforms that intermediate value into the final answer.

Return a final string containing the original input.

## Persistence

The agent must install Koog's snapshot persistence feature:

```kotlin
install(Persistence) {
    storage = storage
}
```

Call `installExtraFeatures()` after installing persistence so tests can attach observers.

## Acceptance criteria

`./gradlew :tasks:11-persistence-snapshot:submissionTest` must pass:

- Running the agent with a session id creates persisted checkpoints in the provided
  `InMemoryPersistenceStorageProvider`.
- The latest checkpoint after a successful run is a tombstone.
- Running two different session ids does not mix their checkpoint data.
- The returned string includes the input text.

The mock executor does not need to return any LLM response if your graph is deterministic.

## Forbidden

- Creating your own storage provider instead of using the `storage` argument.
- File, network, or stdin I/O.
- Ignoring the session id by running the agent manually inside `buildAgent`.
