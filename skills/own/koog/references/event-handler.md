# EventHandler

Package: `ai.koog.agents.features.eventHandler.feature`. Lightweight lifecycle hooks for tool calls, LLM calls, nodes, streaming. For structured trace events to a sink (file/remote/db), use [tracing.md](tracing.md) instead.

## Install

Two equivalent syntaxes:

```kotlin
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.features.eventHandler.feature.handleEvents

// Shorthand
val agent = AIAgent(...) {
    handleEvents {
        onAgentStarting   { ctx -> println("starting: ${ctx.agent.id}") }
        onAgentCompleted  { ctx -> println("result: ${ctx.result}") }
    }
}

// Equivalent — explicit install()
val agent = AIAgent(...) {
    install(EventHandler) {
        onAgentStarting  { ctx -> println("starting: ${ctx.agent.id}") }
        onAgentCompleted { ctx -> println("result: ${ctx.result}") }
    }
}
```

## All callbacks

### Agent lifecycle

```kotlin
handleEvents {
    onAgentStarting        { ctx -> /* ctx.agent, ctx.runId */ }
    onAgentCompleted       { ctx -> /* ctx.result */ }
    onAgentExecutionFailed { ctx -> /* ctx.error */ }
    onAgentClosing         { ctx -> /* cleanup */ }
}
```

### Strategy lifecycle

```kotlin
handleEvents {
    onStrategyStarting  { ctx -> /* ctx.strategy.name */ }
    onStrategyCompleted { ctx -> /* ctx.result */ }
}
```

### Node execution

```kotlin
handleEvents {
    onNodeExecutionStarting  { ctx -> /* ctx.node.name, ctx.input */ }
    onNodeExecutionCompleted { ctx -> /* ctx.node.name, ctx.input, ctx.output */ }
    onNodeExecutionFailed    { ctx -> /* ctx.node.name, ctx.error */ }
}
```

### LLM calls

```kotlin
handleEvents {
    onLLMCallStarting  { ctx -> /* ctx.prompt, ctx.tools */ }
    onLLMCallCompleted { ctx -> /* ctx.responses */ }
}
```

### Tool execution

```kotlin
handleEvents {
    onToolCallStarting       { ctx -> /* ctx.toolName, ctx.toolArgs */ }
    onToolCallCompleted      { ctx -> /* ctx.result */ }
    onToolCallFailed         { ctx -> /* ctx.throwable */ }
    onToolValidationFailed   { ctx -> /* ctx.toolName */ }
}
```

## Complete monitoring example

```kotlin
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.features.eventHandler.feature.handleEvents
import ai.koog.prompt.streaming.StreamFrame

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    toolRegistry = toolRegistry,
    systemPrompt = "You are a helpful assistant.",
) {
    handleEvents {
        onAgentStarting        { ctx -> println("[AGENT] start ${ctx.agent.id} run=${ctx.runId}") }
        onAgentCompleted       { ctx -> println("[AGENT] done ${ctx.result}") }
        onAgentExecutionFailed { ctx -> println("[AGENT] FAIL ${ctx.error}") }

        onLLMCallStarting  { ctx -> println("[LLM] sending, ${ctx.tools.size} tools") }
        onLLMCallCompleted { ctx -> println("[LLM] got ${ctx.responses.size} response(s)") }

        onToolCallStarting  { ctx -> println("[TOOL] ${ctx.toolName}(${ctx.toolArgs})") }
        onToolCallCompleted { ctx -> println("[TOOL] -> ${ctx.result}") }
        onToolCallFailed    { ctx -> println("[TOOL] FAIL ${ctx.throwable.message}") }

        onStrategyStarting  { ctx -> println("[STRATEGY] ${ctx.strategy.name} start") }
        onStrategyCompleted { ctx -> println("[STRATEGY] done ${ctx.result}") }

        onNodeExecutionStarting  { ctx -> println("[NODE] ${ctx.node.name} <- ${ctx.input}") }
        onNodeExecutionCompleted { ctx -> println("[NODE] ${ctx.node.name} -> ${ctx.output}") }
    }
}
```

## Guidance

- For one-off prints during dev, use `handleEvents` — fewer lines than a custom feature available in docs below.
- For metrics / file output / DB writes, prefer [tracing.md](tracing.md) — same underlying events, but with built-in processors and filters.
- Streaming frames are very chatty. Filter early  rather than logging everything.

Docs: https://docs.koog.ai/features/agent-event-handlers/