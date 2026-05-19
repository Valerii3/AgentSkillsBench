# Persistence (snapshots)

Package: `ai.koog.agents.snapshot.feature`. Save agent state checkpoints so a run can be replayed, audited, or inspected.

## Install

```kotlin
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.InMemoryPersistenceStorageProvider

val agent = AIAgent(...) {
    install(Persistence) {
        storage                    = InMemoryPersistenceStorageProvider()
        enableAutomaticPersistence = true             // checkpoint after each node
    }
}
```

## Storage providers

```kotlin
import ai.koog.agents.snapshot.feature.*
import kotlinx.io.files.Path

// In-memory — lost on restart, fine for unit tests / short-lived agents.
storage = InMemoryPersistenceStorageProvider()

// File-based — survives restart.
storage = FilePersistenceStorageProvider(Path("checkpoints/"))

// Disabled — install the feature but skip writes.
storage = NoPersistencyStorageProvider()
```

Implement `PersistenceStorageProvider` directly for a DB- or object-store-backed implementation.

```kotlin
class MyCustomStorageProvider<MyFilterType> : PersistenceStorageProvider<MyFilterType> {
    override suspend fun getCheckpoints(sessionId: String, filter: MyFilterType?): List<AgentCheckpointData> {
        TODO("Not yet implemented")
    }

    override suspend fun saveCheckpoint(sessionId: String, agentCheckpointData: AgentCheckpointData) {
        TODO("Not yet implemented")
    }

    override suspend fun getLatestCheckpoint(sessionId: String, filter: MyFilterType?): AgentCheckpointData? {
        TODO("Not yet implemented")
    }
}
```

## Guidance

- Install Persistence only when you actually need raw state snapshots — replay, audit, or time-travel debugging.
- Use `InMemoryPersistenceStorageProvider` while iterating; switch to `FilePersistenceStorageProvider` when snapshots must survive a restart.
- For *observing* what an agent did rather than re-running it, install [tracing.md](tracing.md) — persistence is for state, tracing is for events.

## When to use ChatMemory instead

For "remember across runs" or "resume from where we left off," don't reach for rollback / `restoreCheckpoint(...)`. Install **ChatMemory** and pass a stable session id to `agent.run(input, sessionId)` — see [memory.md](memory.md).

Docs: https://docs.koog.ai/features/agent-persistence/