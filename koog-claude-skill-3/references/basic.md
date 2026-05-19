# BASIC agent

Use BASIC for most Koog requests: chat assistants, simple tool-calling agents, app automation, demos, and production agents that do not need custom strategy or explicit graph control.

## When to choose

- User asks for “an agent”, “chatbot”, “assistant”, “tool-calling agent”, “RAG agent”, or “Koog setup”.
- The workflow can be handled by a standard `AIAgent` loop.
- The user wants features such as tracing, memory, persistence, OpenTelemetry, or MCP.

## Shape

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    systemPrompt = "You are a helpful assistant.",
    toolRegistry = toolRegistry,
    maxIterations = 10,
) {
    // install features only when needed
}
```

## Guidance

- Start with BASIC and add only the requested tools/features.
- Keep `systemPrompt` explicit about role, constraints, and when to use tools.
- Add `maxIterations` whenever tools or loops are involved.
- For Java requests, use the same fields through Koog’s builder-style API.
