# Agent persistence (deep dive)

Use this when the user needs checkpoints, rollback, or to resume agent execution across process restarts.

A **checkpoint** captures: full message history, current node, current input, and a timestamp. Each checkpoint has a unique ID tied to an agent run.

## Installation

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = OllamaModels.Meta.LLAMA_3_2
) {
    install(Persistence) {
        storage = InMemoryPersistenceStorageProvider()
        // enableAutomaticPersistence = true  // default; checkpoints after every node
    }
}
```

## Built-in storage providers

- `InMemoryPersistenceStorageProvider` — RAM only; lost on restart. Good for development and unit tests.
- `FilePersistenceStorageProvider` — JSON files on disk. Good for single-process apps.
- `NoPersistenceStorageProvider` — default no-op; same as not installing the feature.

## Continuous vs manual persistence

`enableAutomaticPersistence` (default `true`) makes Koog snapshot after every node. Set it to `false` if you only want named checkpoints at specific moments:

```kotlin
install(Persistence) {
    enableAutomaticPersistence = false
}
```

## Creating a checkpoint manually

```kotlin
suspend fun example(context: AIAgentContext, outputData: Any?, outputType: KType) {
    val checkpoint = context.persistence().createCheckpointAfterNode(
        agentContext = context,
        nodePath = context.executionInfo.path(),
        lastOutput = outputData,
        lastOutputType = outputType,
        checkpointId = context.runId,
        version = 0L
    )
    val checkpointId = checkpoint?.checkpointId
}
```

Or use the shorthand `context.withPersistence { ctx -> createCheckpointAfterNode(...) }`.

## Rolling back

```kotlin
context.persistence().rollbackToCheckpoint(checkpointId, context)
// or
context.persistence().rollbackToLatestCheckpoint(context)
```

## Side effects need inverses

If a tool produces external side effects (DB insert, file write, API call), restoring agent state alone won't undo those. Register matching inverse tools:

```kotlin
install(Persistence) {
    enableAutomaticPersistence = true
    rollbackToolRegistry = RollbackToolRegistry {
        // For every `createUser` call, when rolling back, Koog invokes `removeUser`
        // in reverse order with the same arguments.
        registerRollback(::createUser, ::removeUser)
    }
}
```

Contract: `removeUser` must accept the exact same arguments as `createUser`. You're responsible for making sure it actually undoes the side effect. If it doesn't, your "rollback" leaves orphaned state.

## Custom storage provider

Implement `PersistenceStorageProvider<F>` (where `F` is your filter type):

```kotlin
class MyCustomStorageProvider<F> : PersistenceStorageProvider<F> {
    override suspend fun getCheckpoints(sessionId: String, filter: F?): List<AgentCheckpointData> = TODO()
    override suspend fun saveCheckpoint(sessionId: String, agentCheckpointData: AgentCheckpointData) = TODO()
    override suspend fun getLatestCheckpoint(sessionId: String, filter: F?): AgentCheckpointData? = TODO()
}

install(Persistence) {
    storage = MyCustomStorageProvider<Any>()
}
```

Plug it into any database or distributed store.

## Setting execution points directly

For fine-grained control beyond replay-from-checkpoint:

```kotlin
context.persistence().setExecutionPoint(
    agentContext = context,
    nodePath = context.executionInfo.path(),
    messageHistory = customMessageHistory,
    input = customInput
)

context.persistence().setExecutionPointAfterNode(
    agentContext = context,
    nodePath = context.executionInfo.path(),
    messageHistory = customMessageHistory,
    output = customOutput
)
```

Useful for branching experiments — "what would have happened if the agent had this history instead?"

## Best practices

- Default to in-memory storage in dev, file/db in prod.
- If automatic persistence kills perf, disable it and create explicit checkpoints at the end of meaningful phases.
- Never store secrets in checkpoints — the message history will contain them. Sanitize first.
- Test rollback on every side-effecting tool. A "remove" that doesn't actually remove is worse than no rollback.
- For multi-user / multi-tenant backends, choose a `sessionId` that includes the user/tenant so checkpoints don't bleed.

Source: https://docs.koog.ai/features/agent-persistence/
