# Event hooks

Use event hooks for custom monitoring, logging, policy checks, or lifecycle interception without writing a full feature.

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    systemPrompt = "...",
    toolRegistry = toolRegistry,
) {
    handleEvents {
        onAgentStarting { ctx -> /* ... */ }
        onToolCallCompleted { ctx -> /* ... */ }
        onLLMCallCompleted { ctx -> /* ... */ }
    }
}
```

## Guidance

- Prefer hooks for lightweight cross-cutting concerns; promote to a custom `AIAgentFeature` when state is needed.
- Keep handlers fast and non-blocking — they run in the agent's pipeline.
- Use hooks for redaction, rate-limit checks, and audit logs.
- Don't mutate prompts from hooks; use a strategy node instead.
