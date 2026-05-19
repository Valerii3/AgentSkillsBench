# Memory

Koog has **two independent memory features**. Pick by what the agent should remember:

| Feature | Stores | Use when |
|---|---|---|
| **ChatMemory** | Raw conversation messages, scoped by session/conversation id. | The agent should remember "what we just talked about" across runs of the same session. |
| **LongTermMemory** | Embedded knowledge in a vector/record store; retrieved as RAG context. | The agent should recall facts, preferences, or knowledge across sessions, users, or products. |

The two can be combined: ChatMemory keeps the recent dialogue, LongTermMemory injects relevant background facts.

---

## ChatMemory — conversation history

Module: `ai.koog:agents-features-memory:$koogVersion`.

### Install

```kotlin
import ai.koog.agents.memory.feature.ChatMemory

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
) {
    install(ChatMemory) {
        chatHistoryProvider = MyDatabaseChatHistoryProvider()
        windowSize(20)
        filterMessages { it is Message.User || it is Message.Assistant }
    }
}
```

### Session-based history

Pass a session/conversation id as the second `run` argument. Each id is an isolated history.

```kotlin
agent.run("What is the capital of France?", "session-1")
agent.run("And what about Germany?", "session-1")  // continues session-1
agent.run("Hi, who am I?",            "session-2")  // separate history
```

### Custom history provider

Implement `ChatHistoryProvider` to back history with your own storage:

```kotlin
class MyDatabaseChatHistoryProvider(private val db: Database) : ChatHistoryProvider {
    override suspend fun store(conversationId: String, messages: List<Message>) {
        db.saveMessages(conversationId, messages)
    }

    override suspend fun load(conversationId: String): List<Message> =
        db.loadMessages(conversationId) ?: emptyList()
}
```

### Built-in preprocessors

| Preprocessor | Effect |
|---|---|
| `windowSize(n)` | Keep only the last `n` messages. |
| `filterMessages { … }` | Keep messages matching the predicate. |

Preprocessors run **in declaration order** before load and store, so put filters before window-size when you want the window to apply over filtered messages.

---

## LongTermMemory — RAG-style facts

Use LongTermMemory when the agent should retrieve relevant context (preferences, prior decisions, domain knowledge) before each LLM call.

The feature has two independent halves:

- **Retrieval** — augments the prompt with context retrieved from storage before the LLM call.
- **Ingestion** — persists messages into storage for future retrieval.

### Install

```kotlin
import ai.koog.agents.memory.feature.LongTermMemory
import ai.koog.agents.memory.storage.InMemoryRecordStorage
import ai.koog.agents.memory.search.SimilaritySearchStrategy
import ai.koog.agents.memory.ingest.IngestionTiming

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
) {
    install(LongTermMemory) {
        storage = InMemoryRecordStorage()             // swap for a vector DB in prod
        searchStrategy = SimilaritySearchStrategy()
        ingestionTiming = IngestionTiming.ON_AGENT_COMPLETION  // or ON_LLM_CALL
        // optional: namespace = "user-42"
    }
}
```

### Customisation hooks

| Hook | Purpose |
|---|---|
| `SystemPromptAugmenter` / `UserPromptAugmenter` / custom lambda | How retrieved context is injected into the prompt. |
| Query extractor | What text is used to search storage for each LLM call. |
| `FilteringExtractionStrategy` | Which messages get ingested into storage. |
| `IngestionTiming.ON_LLM_CALL` vs `ON_AGENT_COMPLETION` | When to write — per-call (intra-session RAG) or once at the end. |
| `namespace` | Scope storage so multiple users/products don't collide. |

### Manual access from a node

Disable automatic ingestion/retrieval and drive it from a custom node when you need full control:

```kotlin
val recall by node<String, String> { input ->
    withLongTermMemory {
        val context = retrieve(query = input, topK = 5)
        // use `context` in the prompt, return enriched input
        "$input\n\nRelevant context:\n${context.joinToString("\n")}"
    }
}

val remember by node<String, String> { output ->
    withLongTermMemory { ingest(text = output, metadata = mapOf("source" to "agent")) }
    output
}
```

### Storage backends

- `InMemoryRecordStorage()` — testing and small demos; lost on restart.
- Vector DB adapters (e.g. Qdrant, pgvector) — production; check the `agents-features-memory` module for the adapter you need.

---

## Guidance

- Use **ChatMemory** for "remember the conversation"; use **LongTermMemory** for "remember facts beyond the conversation".
- Always set a `windowSize` for ChatMemory in production — otherwise prompts grow unbounded.
- Always set a `namespace` (or scope) for LongTermMemory when more than one user or product shares storage.
- Prefer `IngestionTiming.ON_AGENT_COMPLETION` unless you need intra-session retrieval; `ON_LLM_CALL` is more expensive.
- Encrypt at-rest storage when memory holds personal or sensitive data.
- Don't enable memory by default in demos — it makes runs non-reproducible.
