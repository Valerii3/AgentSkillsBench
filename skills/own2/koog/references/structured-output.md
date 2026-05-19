# Structured output

Use when later code needs a typed value out of the LLM — a decision, a route, a parsed report, or any JSON-shaped record. Three layers in increasing power:

1. **Define the schema** — `JsonStructure.create<T>()` from a `@Serializable` data class.
2. **Pick a request mode** — `StructuredRequest.Manual` (prompt-based, most compatible) or `StructuredRequest.Native` (provider response_format).
3. **Recover from malformed output** — `StructureFixingParser(fixingModel, retries)`.

## Imports

```kotlin
import ai.koog.prompt.structure.StructuredRequest          // sealed: Manual, Native
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.json.JsonStructure          // was JsonStructuredData
import ai.koog.prompt.executor.model.StructureFixingParser  // moved from prompt.structure in 0.7.x

// Strategy DSL nodes
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.ext.agent.structuredOutputWithToolsStrategy
```

## Define the data class

Use `@LLMDescription` on the class and each property — it flows into the JSON schema the LLM sees.

```kotlin
@Serializable
@SerialName("RouteDecision")
@LLMDescription("Decision for routing the user request.")
data class RouteDecision(
    @property:LLMDescription("Name of the selected route.")
    val route: String,
    @property:LLMDescription("Short reason for the route.")
    val reason: String,
)

val structure = JsonStructure.create<RouteDecision>()
// or explicit:
val structure = JsonStructure.create(
    id = "RouteDecision",
    serializer = RouteDecision.serializer(),
)
```

## Auto-fix malformed JSON

```kotlin
val fixingParser = StructureFixingParser(
    fixingModel = OpenAIModels.Chat.GPT4oMini,   // any LLModel — usually a cheap one
    retries = 3,
)

// Standalone (after any agent returns raw text):
val typed: RouteDecision = fixingParser.parse(executor, structure, rawText)
```

## Pattern 1 — `nodeLLMRequestStructured` in a custom strategy (cleanest)

```kotlin
val routeStrategy = strategy<String, RouteDecision>("route") {
    val nodeAsk    by nodeLLMRequest()
    val nodeStruct by nodeLLMRequestStructured<RouteDecision>(
        fixingParser = fixingParser,
    )

    edge(nodeStart  forwardTo nodeAsk)
    edge(nodeAsk    forwardTo nodeStruct onAssistantMessage { true })
    edge(nodeStruct forwardTo nodeFinish
            onCondition { it.isSuccess }
            transformed { it.getOrThrow().structure })
}

val agent = AIAgent(
    promptExecutor = executor,
    llmModel       = OpenAIModels.Chat.GPT4oMini,
    strategy       = routeStrategy,
    systemPrompt   = "Classify the request and return a RouteDecision.",
)
val typed: RouteDecision = agent.run("Refund my last order")
```

## Pattern 2 — `structuredOutputWithToolsStrategy` (single line, model-dependent)

Use when you also want tool-calling alongside the typed output. Works reliably with OpenAI native structured output; some OpenRouter-served models break tool calls in this mode.

```kotlin
val config = StructuredRequestConfig<RouteDecision>(
    default    = StructuredRequest.Manual(structure),
    byProvider = mapOf(LLMProvider.OpenAI to StructuredRequest.Native(structure)),
)

val agent = AIAgent(
    promptExecutor = executor,
    llmModel       = OpenAIModels.Chat.GPT4o,
    strategy       = structuredOutputWithToolsStrategy(config, fixingParser = fixingParser),
    toolRegistry   = toolRegistry,
)
val typed: RouteDecision = agent.run("input")
```

## Pattern 3 — `chatAgentStrategy` + parse afterwards (most compatible)

When a model breaks `structuredOutputWithToolsStrategy`, run a normal chat agent and parse the final string.

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel       = OpenRouterModels.DeepSeekV30324,
    strategy       = chatAgentStrategy(),
    toolRegistry   = toolRegistry,
    systemPrompt   = "... return JSON matching RouteDecision ...",
)
val raw   = agent.run("input")
val typed = fixingParser.parse(executor, structure, raw)
```

## Pattern 4 — `requestLLMStructured` inside a functional strategy or custom node

```kotlin
val strategy = functionalStrategy<String, RouteDecision> { input ->
    val r = requestLLMStructured<RouteDecision>(
        message      = input,
        fixingParser = fixingParser,
    )
    r.getOrThrow().structure
}
```

## `StructuredRequest` modes

- `StructuredRequest.Manual(structure)` — schema goes into the prompt as a user message. Most compatible; ignores native `response_format`.
- `StructuredRequest.Native(structure)` — uses the provider's structured-output API. Only the schema is sent, examples are dropped.

## Guidance

- Default to **Pattern 1** (`nodeLLMRequestStructured` in custom strategy) when you need both tools and a typed final answer.
- Always wire a `StructureFixingParser` if downstream code cannot recover from malformed JSON — costs one extra LLM call only on failure.
- Handle `Result.isFailure` explicitly so callers can fall back rather than crash.
- The schema is generated from the kotlinx serializer — `@SerialName` and `@LLMDescription` are the only knobs the LLM sees, so make them meaningful.

Docs: https://docs.koog.ai/structured-output/