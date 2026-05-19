# Features

Koog features extend agent behavior. Install only the features the user needs.

General pattern:

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    systemPrompt = "You are a helpful assistant.",
    toolRegistry = toolRegistry,
) {
    install(Tracing) {
        // feature configuration
    }
}
```

## Feature selection

| Feature | Use when | Docs |
|---|---|---|
| Event handling | Need hooks around agent lifecycle, tool calls, errors, or custom monitoring. | https://docs.koog.ai/features/ |
| Tracing | Need detailed logs/debug traces of agent runs. | https://docs.koog.ai/features/tracing/ |
| Chat memory | Need to store/retrieve chat message history between runs. | https://docs.koog.ai/features/chat-memory/ |
| Agent memory | Need arbitrary facts/data stored and reused during or between runs. | https://docs.koog.ai/features/agent-memory/ |
| Long-term memory | Need persistent memory backed by embeddings/RAG/vector storage. | https://docs.koog.ai/features/long-term-memory/ |
| Agent persistence | Need checkpoint/restore or fault tolerance for long-running agents. | https://docs.koog.ai/features/agent-persistence/ |
| OpenTelemetry | Need spans/metrics/logs or export to Jaeger, Langfuse, or W&B Weave. | https://docs.koog.ai/features/opentelemetry/ |
| MCP | Need tools from MCP servers such as Playwright, Google Maps, or custom MCP servers. | https://docs.koog.ai/model-context-protocol/ |

## Production reminders

- Add tracing/OpenTelemetry before debugging complex tool loops.
- Add persistence for multi-step workflows that should recover after crashes.
- Add memory only with a clear retention policy.
- Keep API keys in environment variables or secret managers.
- Consider `maxIterations` and tool-side timeouts to prevent runaway loops.
