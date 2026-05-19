# Persistence

Use **Persistence** to save and restore agent state checkpoints. Useful for fault tolerance, time-travel debugging, and rolling back side-effects after a failure. Pairs naturally with GRAPH agents — each node transition is a candidate checkpoint.

Package: `ai.koog.agents.snapshot.feature`.

## Install

```kotlin
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.feature.InMemoryPersistenceStorageProvider

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    strategy = strategy,
    toolRegistry = toolRegistry,
) {
    install(Persistence) {
        storage = InMemoryPersistenceStorageProvider()
        enableAutomaticPersistence = true        // checkpoint after every node
        rollbackStrategy = RollbackStrategy.Default
    }
}
```

## Storage providers

| Provider | Survives restart? | Use when |
|---|---|---|
| `InMemoryPersistenceStorageProvider()` | No | Tests, demos, short-lived runs. |
| `FilePersistenceStorageProvider(Path("checkpoints/"))` | Yes | Local persistence, single-node deployments. |
| `NoPersistencyStorageProvider()` | — | Explicitly disable persistence (for tests/branches). |

```kotlin
import ai.koog.agents.snapshot.feature.FilePersistenceStorageProvider
import kotlinx.io.files.Path

storage = FilePersistenceStorageProvider(Path("agent-state/"))
```

For multi-node deployments, implement `PersistenceStorageProvider` over your own database/object store.

## Rollback strategies

| Strategy | Behaviour |
|---|---|
| `RollbackStrategy.Default` | Full state-machine checkpoint — resumes at the exact node where the snapshot was taken. |
| `RollbackStrategy.MessageHistoryOnly` | Lightweight: only the prompt/message history is checkpointed. |

Default is what you want when graph state matters; the message-only variant is cheaper when only the conversation needs to survive.

## Rollback for tool side-effects

Restoring a checkpoint also needs to undo any side-effects that already happened (files written, emails sent, rows inserted). Register **rollback handlers** per tool:

```kotlin
import ai.koog.agents.snapshot.feature.RollbackToolRegistry

install(Persistence) {
    storage = FilePersistenceStorageProvider(Path("checkpoints/"))
    enableAutomaticPersistence = true
    rollbackStrategy = RollbackStrategy.Default

    rollbackToolRegistry = RollbackToolRegistry {
        registerRollback(::createFile,     ::deleteFile)
        registerRollback(::sendEmail,      ::retractEmail)
        registerRollback(::updateDatabase, ::revertDatabase)
    }
}
```

If a tool has no inverse, don't register one — but be aware that rolling back past it will re-run it.

## Manual checkpoints from a node

Automatic persistence checkpoints after every node. For coarser control, snapshot only at risky points:

```kotlin
val saveCheckpoint by node<String, String> { input ->
    val persistence = features.get(Persistence)
    persistence?.saveCheckpoint("before-risky-operation")
    input
}

val restoreIfNeeded by node<String, String> { input ->
    if (input.contains("error")) {
        val persistence = features.get(Persistence)
        persistence?.restoreCheckpoint("before-risky-operation")
    }
    input
}
```

Combine with `enableAutomaticPersistence = false` when you want only named checkpoints.

## Fault-tolerant pattern

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    strategy = chatAgentStrategy(),
    toolRegistry = toolRegistry,
    systemPrompt = "You are a reliable assistant.",
) {
    install(Persistence) {
        storage = FilePersistenceStorageProvider(Path("agent-state/"))
        enableAutomaticPersistence = true
        rollbackStrategy = RollbackStrategy.Default
    }

    handleEvents {
        onAgentExecutionFailed { ctx ->
            println("Agent failed: ${ctx.error}. State can be restored from checkpoint.")
        }
    }
}
```

## Guidance

- Use Persistence with GRAPH agents whose nodes are real progress steps; for one-shot BASIC agents it's usually overkill.
- Keep checkpoints small — store IDs and state references, not large payloads.
- Decide rollback policy explicitly: full state machine (`Default`) vs. message-only (`MessageHistoryOnly`).
- Register rollback handlers for every destructive tool — otherwise restoring a checkpoint won't undo what the tool already did.
- Prefer file/db storage in production; in-memory storage is for tests only.
- Combine with [tracing.md](tracing.md) when debugging — the trace tells you which checkpoint to restore from.
