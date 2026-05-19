# Tracing

Use Tracing to capture events during agent execution for debugging, monitoring, and auditing. Events cover the agent lifecycle, strategy/node execution, LLM calls and tool calls.

Package: `ai.koog.agents.features.tracing.feature`

## Install

`Tracing` is installed in the agent config block. It does nothing on its own — you attach one or more **message processors** that decide where trace events go.

```kotlin
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageLogWriter
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageFileWriter
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

val logger = KotlinLogging.logger {}

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    systemPrompt = "...",
    toolRegistry = toolRegistry,
) {
    install(Tracing) {
        addMessageProcessor(TraceFeatureMessageLogWriter(logger))
        addMessageProcessor(TraceFeatureMessageFileWriter(
            Path("/tmp/agent-trace.log"),
            { path -> SystemFileSystem.sink(path).buffered() }
        ))
    }
}
```

You can attach **multiple processors** — each receives every (filtered) message.

## Built-in processors

| Processor | Output | Use when |
|---|---|---|
| `TraceFeatureMessageLogWriter(logger)` | kotlin-logging logger | Local dev, console/log file |
| `TraceFeatureMessageFileWriter(path, sinkFactory)` | File on disk | Persistent local trace, post-mortem |
| `TraceFeatureMessageRemoteWriter(url, client)` | HTTP endpoint | Centralised collector / remote service |

For full production observability (spans, metrics, exporters) prefer the OpenTelemetry feature instead — see [opentelemetry.md](opentelemetry.md).

## Filter messages

Most runs produce a lot of events. Use `messageFilter` in the install block to keep only the messages you care about. The filter is a predicate `(FeatureEvent) -> Boolean`; only messages that return `true` are forwarded to the processors.

```kotlin
install(Tracing) {
    // Only LLM calls and tool calls — drop node-level events
    messageFilter = { event ->
        event is LLMCallStartEvent ||
        event is LLMCallEndEvent ||
        event is ToolCallEvent ||
        event is ToolCallResultEvent
    }

    addMessageProcessor(TraceFeatureMessageLogWriter(logger))
}
```

You can also filter inside a custom processor (see below) — the `messageFilter` option is just a convenience that runs once before fanning out to all processors.

## Custom processor

Implement `FeatureMessageProcessor` (or `TraceFeatureMessageProcessor`) when you want to push events into your own sink — a database, queue, metrics system, or test harness.

```kotlin
import ai.koog.agents.core.feature.message.FeatureMessageProcessor

class DbTraceWriter(private val db: MyDb) : FeatureMessageProcessor {
    override suspend fun processMessage(message: FeatureMessage) {
        // message has eventType, timestamp, and event-specific data
        db.insertTrace(message)
    }

    override suspend fun close() { /* flush/close resources */ }
}

install(Tracing) {
    addMessageProcessor(DbTraceWriter(myDb))
}
```

## Traced events (reference)

Tracing piggybacks on the EventHandler pipeline — every lifecycle event is available:

- Agent: `AgentStarting`, `AgentExecutionCompleted`, `AgentExecutionFailed`, `AgentClosed`
- Strategy: `StrategyStarted`, `StrategyCompleted`
- Node: `NodeExecutionStarted`, `NodeExecutionCompleted`, `NodeExecutionFailed`
- LLM: `LLMCallStarted`, `LLMCallCompleted`, `LLMStreamingStarted`, `LLMStreamingFrameReceived`, `LLMStreamingCompleted`, `LLMStreamingFailed`
- Tool: `ToolCallStarted`, `ToolCallCompleted`, `ToolCallFailed`, `ToolValidationFailed`

Use these event types in `messageFilter` or in a custom processor's `when` branches.

## Guidance

- Add tracing **before** you start debugging complex tool loops or graph transitions — it is faster than adding `println`s after the fact.
- Always set a `messageFilter` in production; streaming frames in particular flood logs.
- Prefer a log writer in dev, a file writer in CI, and a remote/custom processor in production.
- Multiple processors are fine — e.g. log writer + file writer in parallel.
- For metrics, distributed traces, or exporters, install OpenTelemetry instead of layering custom processors here.
