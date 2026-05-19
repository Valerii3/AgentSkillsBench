# History compression (deep dive)

Use this when SKILL.md's quick recipe isn't enough — you need a custom strategy, fine-grained timing of compression, or memory preservation.

## When to compress

Two natural points:

1. **When context becomes too long** — gate a compression edge on `prompt.messages.size > N`.
2. **Between logical phases (subgraphs)** — compress after collect, before decide.

## Built-in `HistoryCompressionStrategy` variants

| Strategy | Behavior | Best for |
|---|---|---|
| `WholeHistory` *(default)* | Replace everything with one TLDR. | General long conversations. |
| `FromLastNMessages(n)` | TLDR only the last `n` messages; drop older. | When only recent state matters. |
| `Chunked(n)` | Split into chunks of `n`, TLDR each. | Preserve progress across long sessions. |
| `RetrieveFactsFromHistory(*concepts)` | Extract specific facts by `Concept`, drop the rest. | When you know what facts matter. |

`Concept(keyword, description, factType = FactType.SINGLE | FactType.MULTIPLE)` — tell the LLM exactly what to fish out and how many items to expect.

```kotlin
val compressHistory by nodeLLMCompressHistory<ProcessedInput>(
    strategy = RetrieveFactsFromHistory(
        Concept(
            keyword = "user_preferences",
            description = "User's preferences for the recommendation system...",
            factType = FactType.MULTIPLE
        ),
        Concept(
            keyword = "issue_solved",
            description = "Was the initial user's issue resolved?",
            factType = FactType.SINGLE
        )
    )
)
```

## Triggering by message count

```kotlin
private suspend fun AIAgentContext.historyIsTooLong(): Boolean =
    llm.readSession { prompt.messages.size > 100 }

val strategy = strategy<String, String>("with-compression") {
    val callLLM by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()
    val compressHistory by nodeLLMCompressHistory<ReceivedToolResult>()

    edge(nodeStart forwardTo callLLM)
    edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
    edge(callLLM forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo compressHistory onCondition { historyIsTooLong() })
    edge(compressHistory forwardTo sendToolResult)
    edge(executeTool forwardTo sendToolResult onCondition { !historyIsTooLong() })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
}
```

The key trick: the compression edge condition is `historyIsTooLong()` and the no-op edge is `!historyIsTooLong()`. Both edges leave from `executeTool` — Koog picks the satisfied one.

## Between subgraphs

```kotlin
val collectInformation by subgraph<String, String> { /* ... */ }
val compressHistory     by nodeLLMCompressHistory<String>()
val makeTheDecision     by subgraph<String, String> { /* ... */ }

nodeStart then collectInformation then compressHistory then makeTheDecision
```

## In a custom node

```kotlin
llm.writeSession {
    replaceHistoryWithTLDR(strategy = HistoryCompressionStrategy.Chunked(10))
}
```

## Memory preservation

If you use the memory feature (Chat memory, Agent memory, Long-term memory), set `preserveMemory = true` so fact-retrieval messages survive compression:

```kotlin
val compressHistory by nodeLLMCompressHistory<ProcessedInput>(
    strategy = HistoryCompressionStrategy.WholeHistory,
    preserveMemory = true
)

// or in a custom node:
llm.writeSession {
    replaceHistoryWithTLDR(
        strategy = HistoryCompressionStrategy.WholeHistory,
        preserveMemory = true
    )
}
```

## Custom strategy (Kotlin only)

Extend `HistoryCompressionStrategy` and implement `compress`:

```kotlin
class MyCustomCompressionStrategy : HistoryCompressionStrategy() {
    override suspend fun compress(
        llmSession: AIAgentLLMWriteSession,
        memoryMessages: List<Message>
    ) {
        val originalMessages = llmSession.prompt.messages

        val importantMessages = llmSession.prompt.messages
            .filter { it.content.contains("important") }
            .filterIsInstance<Message.Response>()

        // You can also delegate to the LLM inside compress:
        //   llmSession.requestLLMWithoutTools()
        // Or temporarily swap models:
        //   llmSession.model = AnthropicModels.Opus_4_6
        //   /* ... */
        //   llmSession.model = originalModel  // remember to restore!

        val compressedMessages = composeMessageHistory(
            originalMessages,
            importantMessages,
            memoryMessages
        )
    }
}
```

Use it like any built-in strategy:

```kotlin
val compressHistory by nodeLLMCompressHistory<ProcessedInput>(
    strategy = MyCustomCompressionStrategy()
)
```

## Best practices

- Compress eagerly. Waiting until you hit token limits costs latency and money.
- Pick `FromLastNMessages` for chatty agents where only recent state matters.
- Pick `RetrieveFactsFromHistory` when the task has well-defined "things to remember" (user prefs, ticket numbers, error codes).
- Pick `Chunked` for long sessions where older progress still matters in summary.
- Always test with `preserveMemory = true` if you use any memory feature.
- Avoid compressing too aggressively — if the TLDR is shorter than the original by 10x but the agent now mis-acts, you over-compressed.

Source: https://docs.koog.ai/history-compression/
