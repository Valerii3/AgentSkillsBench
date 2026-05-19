---
name: koog
description: USE THIS SKILL when writing, debugging and reviewing ANY Kotlin/Java projects that use JetBrains Koog, the Kotlin AI agent framework. Covers Koog concepts AIAgent, Graph Based Agents and Functional Agents, PromptExecutor, Tools, Strategies and common features such as structured output, streaming, persistence and tracing.
---

## How to use this skill

1. Start from the project code and use the routing tables below to pick the agent pattern and any features.
2. Open a `references/<file>.md` **only when** the request actually maps to it — references are loaded on demand, not by default. This file holds the *decisions*; each reference holds the *implementation* for one topic.
3. For exact API names, current constructor signatures, or fields that aren't covered in a reference, fetch the relevant page from the canonical docs (links at the bottom).

## Choose the agent pattern

| Situation | Pattern | Where |
|---|---|---|
| Normal chat, simple tool use, single question → single answer. | Basic `AIAgent` with a predefined strategy. | Below: "Basic agent" |
| Mostly linear flow (classify → retrieve → verify → answer) with light branching and selective tool use. | Functional strategy. | [references/functional.md](references/functional.md) |
| Explicit nodes, edges, loops, branching tool sets, subgraphs, or inspectable transitions. | Graph strategy. | [references/graph.md](references/graph.md) |
| A coordinator should delegate to specialised sub-agents (router → weather agent / planner agent / etc.). | Agents-as-tools. | Below: "Other tool sources" |
| Goal-oriented planning where the agent decomposes the task into a plan/execute/critique loop. | Planner / GOAP strategy. | `https://docs.koog.ai/agents/` |

## Basic agent

```kotlin
AIAgent(
    promptExecutor   = executor,
    llmModel         = OpenAIModels.Chat.GPT4oMini,
    systemPrompt     = "You are a helpful assistant.",
    toolRegistry     = toolRegistry,
    temperature      = 0.7,
    maxIterations    = 10,
    // strategy        = singleRunStrategy(),   // default
    // responseProcessor = null,                // optional post-processor
) {
    // optional: install(...) features here
}
```


## Annotation-based tools

For local JVM tools, annotation-based tools are the default. Put related tools in a **public** class that implements `ToolSet`, mark each callable function with `@Tool`, and register the set with `ToolRegistry`. Use `@LLMDescription` on the class, functions, and parameters. Private classes or methods are invisible to the agent.

```kotlin
class MyToolSet : ToolSet {
    @Tool
    fun myTool(): String {
        // Tool implementation
        return "Result"
    }

    @Tool(customName = "customToolName")
    fun anotherTool(): String {
        // Tool implementation
        return "Result"
    }
}

val registry = ToolRegistry {
    tools(MyToolSet())
}
```

## Other tool sources

Annotation tools cover most needs; reach for these only when the situation actually calls for them.

- **Agents as tools** — when a coordinator should delegate to specialised sub-agents. Build each child agent with its own narrow prompt and tools, convert it via the Koog helper, and register the resulting tools on the coordinator.
  Docs: https://docs.koog.ai/tools-overview/
- **MCP tools** — when an external tool server or remote tool catalog is involved. Don't hand-roll the protocol; use `McpToolRegistryProvider` (`fromSseUrl`, `fromTransport`, `fromClient`) and expose a function that returns the registry. 
  Docs: https://docs.koog.ai/model-context-protocol/

## Structured output

When later code needs a typed value out of the LLM (a decision, a route, a parsed record), use Koog's structured output rather than parsing strings ad hoc. See [references/structured-output.md](references/structured-output.md) for the data-class shape, the four request patterns, and `StructureFixingParser`.

## Installing features

Every Koog feature is installed inside the agent's trailing lambda using `install(Feature) { ... }`. Most features also have a sugar helper (`handleEvents { ... }` for `EventHandler`); both forms are equivalent.

```kotlin
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageLogWriter

val agent = AIAgent(
    promptExecutor = executor,
    llmModel       = model,
    toolRegistry   = toolRegistry,
    systemPrompt   = "...",
) {
    install(EventHandler) {
        onToolCallStarting  { ctx -> println("[TOOL] ${ctx.toolName}(${ctx.toolArgs})") }
        onLLMCallCompleted  { ctx -> println("[LLM] ${ctx.responses.size} resp") }
    }
    install(Tracing) {
        addMessageProcessor(TraceFeatureMessageLogWriter(logger))
    }
}
```

### Feature index

| Feature | Install when | How-to |
|---|---|---|
| **EventHandler** | You need lifecycle callbacks for tool calls, LLM calls, nodes, or streaming frames. | [references/event-handler.md](references/event-handler.md) — full callback list + custom `AIAgentFeature` |
| **Tracing** | You want structured trace events written to a log, file, or remote sink, with filtering. | [references/tracing.md](references/tracing.md) |
| **ChatMemory** | The agent should remember "what we just talked about" across runs of the same session. | [references/memory.md](references/memory.md) (ChatMemory section) |
| **LongTermMemory** | The agent should recall facts, preferences, or knowledge across sessions / users (RAG-style retrieval). | [references/memory.md](references/memory.md) (LongTermMemory section) |
| **Structured output** | A node or final answer must produce a typed Kotlin value. | [references/structured-output.md](references/structured-output.md) |
| **Persistence** | Agent state should checkpoint and restore — fault tolerance or replay. | [references/persistence.md](references/persistence.md) |
| **OpenTelemetry** | Production observability with spans, metrics, and an OTLP exporter. | https://docs.koog.ai/features/open-telemetry/ |
| **Custom feature** | None of the above fits — write an `AIAgentFeature` with pipeline interceptors. | [references/event-handler.md](references/event-handler.md) ("Custom feature") |

Install only the features the current behavior actually needs. Stacking features that nobody reads just adds noise to the pipeline.

## Final checklist

- The agent pattern (basic / functional / graph / agents-as-tools / planner) matches the actual complexity of the flow.
- Tool classes and tool functions are public and annotation-based when local tools are used. MCP and agents-as-tools wiring live in small helper files.
- Graphs have a clear start and finish
- Structured-output data classes are `@Serializable` and annotated with `@LLMDescription`. Parse failures are handled, not swallowed.
- Features are installed only where they are needed

## Primary references

- Koog docs: https://docs.koog.ai/
- API reference: https://api.koog.ai/
- Agents overview: https://docs.koog.ai/agents/
- Tools overview: https://docs.koog.ai/tools-overview/
- Model Context Protocol: https://docs.koog.ai/model-context-protocol/
- Structured output: https://docs.koog.ai/structured-output/
- Event handlers: https://docs.koog.ai/features/agent-event-handlers/
- Tracing: https://docs.koog.ai/features/tracing/
- OpenTelemetry: https://docs.koog.ai/features/open-telemetry/
- Chat memory: https://docs.koog.ai/features/chat-memory/
- Agent persistence: https://docs.koog.ai/features/agent-persistence/
- Prompts: https://docs.koog.ai/prompts/