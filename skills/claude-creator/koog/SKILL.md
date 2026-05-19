---
name: koog
description: Use this skill whenever working with Koog, JetBrains' Kotlin AI agent framework, in any capacity. This means writing or modifying Kotlin (or Java) code that uses `AIAgent`, `AIAgentConfig`, `strategy { ... }`, `prompt { ... }`, `ToolRegistry`, `Tool<Args, Result>` / `SimpleTool`, `ToolSet`, `@Tool` / `@LLMDescription` annotations, prompt executors (`simpleOpenAIExecutor`, `simpleAnthropicExecutor`, `MultiLLMPromptExecutor`, etc.), graph nodes (`nodeLLMRequest`, `nodeExecuteTool`, `nodeLLMSendToolResult`, `nodeLLMCompressHistory`, `nodeLLMRequestStructured`), streaming APIs (`requestLLMStreaming`, `StreamFrame`), structured output (`executeStructured`, `requestLLMStructured`), history compression (`replaceHistoryWithTLDR`, `HistoryCompressionStrategy`), persistence/checkpoints, or any `ai.koog.*` import. Also triggers on Gradle/Maven setup mentioning `ai.koog:koog-agents`, on questions about Koog concepts ("how do I make a Koog agent that streams", "ReAct strategy in Koog", "Koog tool with structured args"), and on debugging Koog code. Koog APIs evolve quickly — this skill enforces a "check the docs before coding" loop instead of inventing APIs from memory.
---

# Koog — JetBrains Kotlin AI Agent Framework

Koog is JetBrains' open-source framework for building AI agents on the JVM. The DSL is Kotlin-first; Java has a fluent builder API alongside. Koog also supports Kotlin Multiplatform (JS, WasmJS, Android, iOS), but **annotation-based tools and the JVM-specific `simple*Executor` functions are JVM-only**.

This skill exists because Koog evolves quickly and is easy to get wrong from memory. Class names look obvious but the actual API uses a graph DSL with `by` delegates, suspend functions, `kotlinx.serialization`, and feature-installation patterns. **Invent nothing. When unsure of an exact symbol, read the relevant section here, then if still uncertain, fetch the matching page from `https://docs.koog.ai/` or `https://api.koog.ai/` before writing code.**

## How to use this skill

1. Identify which area applies: agent type, prompts, executors, tools, strategies, features, structured output, streaming, history compression, or persistence.
2. Skim the matching section below. It mirrors the docs verbatim.
3. If the user is on Java, read `references/java-interop.md` and translate examples.
4. For streaming, structured output, history compression, or persistence in depth, open the corresponding file in `references/`.
5. When still uncertain about an exact signature or DSL field, fetch the canonical doc page (links at the bottom).

## Versioning and Gradle setup

Artifact: `ai.koog:koog-agents`. Recent stable per docs: `0.7.1`. **Confirm the latest version** at `https://central.sonatype.com/artifact/ai.koog/koog-agents/` before pinning, or ask the user.

Requirements: JDK 17+, Kotlin 2.2.0+, Gradle 8.0+ or Maven 3.8+.

```kotlin
// build.gradle.kts
dependencies {
    implementation("ai.koog:koog-agents:0.7.1")
}
```

Plain Maven uses `koog-agents-jvm` as the artifactId. Nightly builds (`<next-major>-develop-<date>-<time>`) live at `https://packages.jetbrains.team/maven/p/grazi/grazie-platform-public`.

Always read API keys from environment variables (`OPENAI_API_KEY`, `ANTHROPIC_API_KEY`, `GOOGLE_API_KEY`, `DEEPSEEK_API_KEY`, `OPENROUTER_API_KEY`, `BEDROCK_API_KEY`, `MISTRAL_API_KEY`). Never hardcode them — the docs explicitly warn against this.

## Mental model

A Koog agent is a typed state machine.

- A **prompt executor** wraps one or more LLM clients and routes prompts to them.
- A **strategy** defines the workflow: predefined, a graph (`strategy<In, Out>(...) { ... }`), a function (functional agent), or a planner. The basic agent's built-in strategy loops LLM-call → tool-call → tool-result until the LLM returns a plain assistant message.
- A **`ToolRegistry`** holds tools the agent can call.
- **Features** plug into the agent via `install(...)` in the constructor's trailing lambda — event handlers, persistence, tracing, memory, OpenTelemetry, etc.
- **`AIAgentConfig`** bundles the initial prompt, model, and execution params; you may instead pass these directly to the `AIAgent(...)` constructor for simple cases.

`AIAgent` is generic in input/output types; default is `AIAgent<String, String>`. Run it with `suspend agent.run(input)`.

## Creating an agent — the minimal pattern

```kotlin
import ai.koog.agents.core.agent.AIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.llms.all.simpleOpenAIExecutor
import kotlinx.coroutines.runBlocking

fun main() = runBlocking {
    val agent = AIAgent(
        promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
        llmModel = OpenAIModels.Chat.GPT4o
    )
    val result = agent.run("Hello! How can you help me?")
    println(result)
}
```

Common Kotlin-constructor params (all optional except `promptExecutor` and `llmModel`):

- `systemPrompt: String` — convenience for a single system message.
- `temperature: Double` — LLM randomness.
- `toolRegistry: ToolRegistry` — tools available to the agent.
- `maxIterations: Int` — step cap; **default 50**. Lower for short tasks, raise for long ones.
- `strategy: AIAgentStrategy<I, O>` — replaces the default workflow.
- `agentConfig: AIAgentConfig` — fully configured prompt + model + iteration limit; mutually exclusive with passing the same fields individually.

For richer setups, build an `AIAgentConfig`:

```kotlin
val agentConfig = AIAgentConfig(
    prompt = prompt(id = "assistant", params = LLMParams(temperature = 0.7)) {
        system("You are a helpful assistant.")
    },
    model = OpenAIModels.Chat.GPT4o,
    maxAgentIterations = 10
)

val agent = AIAgent(
    promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
    agentConfig = agentConfig
)
```

`AIAgentConfig` also has `missingToolsConversionStrategy` and `responseProcessor` — look these up in the docs before using.

## Agent types

- **Basic agent** — `AIAgent(...)` without a `strategy`. Built-in loop. Best for "prompt + tools = answer."
- **Graph-based agent** — pass a `strategy<In, Out>("name") { ... }`. Best for branching, custom nodes, multistep pipelines.
- **Functional agent** — logic as a single lambda with access to agent context. Best for quick prototypes.
- **Planner agent** — autonomous plan/execute loops. Two flavors: **LLM-based planners** and **GOAP agents**. Reach for these only when the task really requires multistep goal convergence.

Start basic; migrate to a graph when you need explicit branching or custom nodes.

## Prompts

```kotlin
val p = prompt("calculator_example") {
    system("You are a helpful assistant with access to tools.")
    user("What is 5 + 3?")
    tool {
        call(id = "calc_1", tool = "calculator",
             content = """{"operation":"add","a":5,"b":3}""")
        result(id = "calc_1", tool = "calculator", content = "8")
    }
    assistant("The result of 5 + 3 is 8.")
    user("What is 4 + 5?")
}
```

Message helpers: `system(...)`, `user(...)`, `assistant(...)`, and `tool { call(...); result(...) }`. The `tool` block records a tool call/result pair for few-shot priming.

LLM-level params at prompt build time:

```kotlin
val p = prompt(
    id = "custom",
    params = LLMParams(
        temperature = 0.7,
        numberOfChoices = 1,
        toolChoice = LLMParams.ToolChoice.Auto
    )
) {
    system("You are a creative writing assistant.")
    user("Write a song about winter.")
}
```

Supported `LLMParams` per the docs: `temperature`, `maxTokens`, `numberOfChoices`, `toolChoice`, `schema`, `speculation`. See `https://docs.koog.ai/llm-parameters/`.

Rich text builders (Kotlin only): inside `user { ... }` / `system { ... }` / `assistant { ... }` use `+"text"`, `br()`, `text(...)`, `padding("...") { ... }`, plus `markdown { ... }` and `xml { ... }` DSLs.

Extend an existing prompt: `prompt(basePrompt) { user("follow-up") }`.

For multimodal user messages (images, audio, video, documents), see `https://docs.koog.ai/prompts/prompt-creation/multimodal-content/`.

## Prompt executors

Three implementations:

| Type | Class | Use when |
|---|---|---|
| Single | `SingleLLMPromptExecutor` | One provider, possibly multiple models. |
| Multi | `MultiLLMPromptExecutor` | Several providers behind one executor; switch by model. |
| Routing | `RoutingLLMPromptExecutor` *(experimental — opt in with `@OptIn(ExperimentalRoutingApi::class)`)* | Load-balance or fail over across multiple client instances. |

Pre-defined single-provider `simple*Executor` functions (return a `SingleLLMPromptExecutor`):

- `simpleOpenAIExecutor(apiKey)`, `simpleAzureOpenAIExecutor(...)`
- `simpleAnthropicExecutor(apiKey)`
- `simpleGoogleAIExecutor(apiKey)`
- `simpleOpenRouterExecutor(apiKey)`
- `simpleBedrockExecutor(...)`, `simpleBedrockExecutorWithBearerToken(apiKey)`
- `simpleMistralAIExecutor(apiKey)`
- `simpleOllamaAIExecutor()` / `simpleOllamaAIExecutor("http://localhost:11434")`

Multi-provider with fallback:

```kotlin
val openAIClient = OpenAILLMClient(System.getenv("OPENAI_API_KEY"))
val ollamaClient = OllamaClient()

val multiExecutor = MultiLLMPromptExecutor(
    LLMProvider.OpenAI to openAIClient,
    LLMProvider.Ollama to ollamaClient,
    fallback = MultiLLMPromptExecutor.FallbackPromptExecutorSettings(
        fallbackProvider = LLMProvider.Ollama,
        fallbackModel = OllamaModels.Meta.LLAMA_3_2
    )
)
```

Fallbacks apply only to `execute()` and `executeMultipleChoices()`.

Run a prompt directly:

```kotlin
val response = promptExecutor.execute(
    prompt = prompt("demo") { user("Summarize this.") },
    model = OpenAIModels.Chat.GPT4o
)  // List<Message.Response>
```

Each executor inherits the capabilities (streaming, multi-choice, moderation) of its underlying client.

## Tools

Three flavors:

### 1. Built-in tools

| Tool | Name | Purpose |
|---|---|---|
| `SayToUser` | `__say_to_user__` | Print to console with `Agent says:` prefix |
| `AskUser` | `__ask_user__` | Read a line from stdin |
| `ExitTool` | `__exit__` | End the conversation |
| `ReadFileTool` | `__read_file__` | Read a file, optional 0-based line range |
| `EditFileTool` | `__edit_file__` | Single targeted replacement; can create files |
| `ListDirectoryTool` | `__list_directory__` | Tree listing with depth and glob filters |
| `WriteFileTool` | `__write_file__` | Write text content |

File tools take a `JVMFileSystemProvider.ReadOnly` or `.ReadWrite`:

```kotlin
val toolRegistry = ToolRegistry {
    tool(SayToUser)
    tool(AskUser)
    tool(ExitTool)
    tool(ReadFileTool(JVMFileSystemProvider.ReadOnly))
    tool(ListDirectoryTool(JVMFileSystemProvider.ReadOnly))
    tool(WriteFileTool(JVMFileSystemProvider.ReadWrite))
}
```

### 2. Annotation-based tools (JVM only)

Cleanest path on JVM. Group related tools in a class implementing `ToolSet`:

```kotlin
@LLMDescription("Tools for performing math operations")
class MathTools : ToolSet {
    @Tool
    @LLMDescription("Adds two numbers and returns the result")
    fun add(
        @LLMDescription("First addend") a: Int,
        @LLMDescription("Second addend") b: Int
    ): Int = a + b

    @Tool
    @LLMDescription("Multiplies two numbers and returns the result")
    fun multiply(a: Int, b: Int): Int = a * b
}

val toolRegistry = ToolRegistry {
    tools(MathTools())   // tools(instance) for a ToolSet; tool(::freeFun) for a free fn
}
```

`@Tool(customName = "...")` overrides the tool name. `@LLMDescription("...")` is applied to the class, the function, and **every parameter** — skipping parameter descriptions is the #1 cause of LLMs mis-calling tools.

Combine registries with `+`: `val merged = firstRegistry + secondRegistry`.

For Kotlin Multiplatform code, use the class-based API below instead.

### 3. Class-based tools (multiplatform)

Subclass `Tool<Args, Result>`, or `SimpleTool<Args>` for text-returning tools. `Args` and `Result` must be `@Serializable`:

```kotlin
object CalculatorTool : Tool<CalculatorTool.Args, Int>(
    argsType = typeToken<Args>(),
    resultType = typeToken<Int>(),
    name = "calculator",
    description = "A simple calculator that can add two digits (0-9)."
) {
    @Serializable
    data class Args(
        @property:LLMDescription("First digit (0-9)") val digit1: Int,
        @property:LLMDescription("Second digit (0-9)") val digit2: Int
    ) {
        init {
            require(digit1 in 0..9); require(digit2 in 0..9)
        }
    }

    override suspend fun execute(args: Args): Int = args.digit1 + args.digit2
}
```

For custom result formatting (e.g. Markdown to the LLM): implement `ToolResult.TextSerializable` on the `Result` with `textForLLM(): String`, and override `resultSerializer` using `ToolResultUtils.toTextSerializer<T>()`.

### Tool registry rules

- A tool only becomes callable after it's in a `ToolRegistry`.
- `ToolRegistry.EMPTY` — no tools, useful for pure-LLM agents.
- Use `tool(...)` for a single tool, `tools(...)` for a `ToolSet` instance.
- For Java, never subclass Kotlin `Tool`/`SimpleTool`. See `references/java-interop.md`.
- Inside custom nodes you can call tools directly via `llm.writeSession { callTool(...) | callToolRaw(...) | findTool(KClass).execute(...) | toParallelToolCallsRaw(KClass) }`.

### Graph nodes for tool calls

Inside `strategy { ... }`:

- `nodeExecuteTool` — execute a single tool call from the LLM.
- `nodeExecuteSingleTool` — execute a specific named tool with given args.
- `nodeExecuteMultipleTools` — execute several tool calls in one step.
- `nodeLLMSendToolResult` — send a tool result back and await the next LLM response.
- `nodeLLMSendMultipleToolResults` — same, multiple results.

### Agents as tools

Wrap an agent as a tool so a coordinator agent can call it:

```kotlin
val analysisAgentService = AIAgentService(
    promptExecutor = simpleOpenAIExecutor(apiKey),
    llmModel = OpenAIModels.Chat.GPT4o,
    systemPrompt = "You are a financial analysis specialist.",
    toolRegistry = analysisToolRegistry
)
val analysisAgentTool = analysisAgentService.createAgentTool(
    agentName = "analyzeTransactions",
    agentDescription = "Performs financial transaction analysis",
    inputDescription = "Transaction analysis request",
    inputType = typeToken<String>()
)
```

## Strategies (graph DSL)

Built with `strategy<In, Out>("unique-name") { ... }`. Nodes are declared with `by` delegates; edges with `edge(from forwardTo to onCondition { ... })`. Every strategy has implicit `nodeStart` (typed `In`) and `nodeFinish` (typed `Out`); every path must connect them.

The basic-agent strategy, re-created:

```kotlin
val calculatorAgentStrategy = strategy<String, String>("Simple calculator") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}
```

Edge helpers:

- `onAssistantMessage { predicate }` — fires when previous node produced a `Message.Assistant`; also transforms it to its `content` (`String`) when the destination expects `String`.
- `onToolCall { predicate }` — fires when result is a `Message.Tool.Call`.
- `onIsInstance(Type::class)` — instance match.
- `onCondition { it is X } transformed { ... }` — generic, with output mapping.

Compose linearly: `nodeStart then nodeA then nodeB then nodeFinish`.

### Most-used predefined nodes

Beyond the tool-execution nodes:

- `nodeLLMRequest()` — send current prompt, return `Message.Response`.
- `nodeLLMSendToolResult()` — append tool result and request the LLM.
- `nodeLLMCompressHistory<T>()` — compress history; passes value of type `T` through.
- `nodeLLMRequestStructured<T>(name, examples, fixingParser)` — request a typed structured response.

Full list: `https://docs.koog.ai/nodes-and-components/`. For custom nodes: `https://docs.koog.ai/custom-nodes/`.

### Predefined strategies (`ai.koog.agents.ext.agent`)

- `chatAgentStrategy()` — conversational, tool-using; nudges the LLM toward tools.
- `reActStrategy(reasoningInterval = 1, name = "re_act")` — reason / act / observe cycle for multistep tasks.

```kotlin
val chatAgent = AIAgent(
    promptExecutor = promptExecutor,
    llmModel = OpenAIModels.Chat.O4Mini,
    strategy = chatAgentStrategy(),
    toolRegistry = ToolRegistry { tool(searchTool); tool(weatherTool) }
)
```

(In Java: `AIAgentStrategies.chatAgentStrategy()`, `AIAgentStrategies.reActStrategy(1, "name")` — see `references/java-interop.md`.)

### Subgraphs

For phased pipelines, wrap each phase in `subgraph<In, Out> { ... }`. Subgraphs encapsulate state and are the natural place to insert history compression between phases. See `https://docs.koog.ai/subgraphs-overview/`.

## Features

Features install in the agent constructor's trailing lambda (Kotlin) or via `.install(Feature, config -> {})` (Java). Multiple handlers per event are allowed.

Available features:

- `EventHandler` (via `handleEvents { ... }` in Kotlin) — monitor and react to agent events.
- `Tracing` — detailed run info.
- Chat memory, Agent memory, Long-term memory — different scopes of cross-run storage.
- `Persistence` — checkpoints; see `references/persistence.md`.
- OpenTelemetry — traces to Datadog/Langfuse/Weave.
- Custom features — `https://docs.koog.ai/features/custom-features/`.

Event handler example:

```kotlin
val agent = AIAgent(
    promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
    llmModel = OpenAIModels.Chat.GPT4o,
    toolRegistry = ToolRegistry { tool(::askUser) }
) {
    handleEvents {
        onToolCallStarting { ctx ->
            println("Tool called: ${ctx.toolName} with args ${ctx.toolArgs}")
        }
        onLLMStreamingFrameReceived { ctx -> /* ... */ }
        onLLMStreamingFailed { ctx -> println("Stream error: ${ctx.error}") }
        onLLMStreamingCompleted { /* ... */ }
    }
}
```

Persistence quickstart (full details in `references/persistence.md`):

```kotlin
val agent = AIAgent(
    promptExecutor = executor,
    llmModel = OllamaModels.Meta.LLAMA_3_2
) {
    install(Persistence) {
        storage = InMemoryPersistenceStorageProvider()
    }
}
```

## Structured output (overview)

Define a serializable Kotlin data class, then request it at one of three layers:

```kotlin
@Serializable
@SerialName("WeatherForecast")
@LLMDescription("Weather forecast for a given location")
data class WeatherForecast(
    @property:LLMDescription("Temperature in Celsius") val temperature: Int,
    @property:LLMDescription("Weather conditions") val conditions: String,
    @property:LLMDescription("Chance of precipitation in %") val precipitation: Int
)
```

**Layer 1 — prompt executor:**

```kotlin
val structuredResponse = promptExecutor.executeStructured<WeatherForecast>(
    prompt = prompt("structured-data") {
        system("You are a weather forecasting assistant.")
        user("What is the weather forecast for Amsterdam?")
    },
    model = OpenAIModels.Chat.GPT4oMini,
    examples = exampleForecasts,                          // optional
    fixingParser = StructureFixingParser(OpenAIModels.Chat.GPT4o, retries = 3)  // optional
)
// Result<StructuredResponse<WeatherForecast>>
```

**Layer 2 — inside an agent session:**

```kotlin
val structuredResponse = llm.writeSession {
    requestLLMStructured<WeatherForecast>(examples = exampleForecasts, fixingParser = ...)
}
```

**Layer 3 — as a graph node:**

```kotlin
val getWeatherForecast by nodeLLMRequestStructured<WeatherForecast>(
    name = "forecast-node",
    examples = exampleForecasts,
    fixingParser = StructureFixingParser(OpenAIModels.Chat.GPT4o, retries = 3)
)
```

`@Serializable` is required on every involved class. `@property:LLMDescription` on every field is the biggest accuracy lever. The `fixingParser` retries with an auxiliary LLM when JSON parsing fails — try it before redesigning the schema.

Sealed-class polymorphism is supported but harder for LLMs — flatten if you can. For provider-specific schemas, custom generators, or manual `StructuredRequestConfig`, see `references/structured-output.md`.

## Streaming (overview)

`requestLLMStreaming()` returns `Flow<StreamFrame>` (Kotlin) / `Flow.Publisher<StreamFrame>` (Java).

Frame categories:

- **Delta frames**: `TextDelta`, `ReasoningDelta`, `ToolCallDelta` — incremental, for live UI.
- **Complete frames**: `TextComplete`, `ReasoningComplete`, `ToolCallComplete` — full content, for state.
- **End marker**: `End(finishReason, metaInfo)`.

```kotlin
llm.writeSession {
    appendPrompt { user("Tell me a joke, then call a tool.") }
    requestLLMStreaming().collect { frame ->
        when (frame) {
            is StreamFrame.TextDelta        -> print(frame.text)
            is StreamFrame.ToolCallComplete -> println("\n🔧 ${frame.name}(${frame.content})")
            is StreamFrame.End              -> println("\n[END] ${frame.finishReason}")
            else -> {}
        }
    }
}
```

Helpers: `flow.filterTextOnly()` → `Flow<String>`, `flow.collectText()` → final `String`, and `List<StreamFrame>.toAssistantMessageOrNull() / toToolCallMessages() / toMessageResponses()` for conversion.

For reasoning frames, Markdown-structured streaming, parallel tool dispatch, and event-handler integration, read `references/streaming.md`.

## History compression (overview)

Long conversations exceed token budgets and slow agents down. Compress mid-flow.

In a graph: `nodeLLMCompressHistory<T>(strategy = ..., preserveMemory = ...)`. In a custom node: `llm.writeSession { replaceHistoryWithTLDR(strategy = ...) }`.

Built-in `HistoryCompressionStrategy.*`:

- `WholeHistory` (default) — one TLDR summarizing everything.
- `FromLastNMessages(n)` — TLDR only the last `n` messages.
- `Chunked(n)` — split into chunks of `n`, TLDR each.
- `RetrieveFactsFromHistory(vararg concepts: Concept)` — extract specific facts, drop the rest.

Trigger compression by message count:

```kotlin
private suspend fun AIAgentContext.historyIsTooLong(): Boolean =
    llm.readSession { prompt.messages.size > 100 }

// inside strategy { ... }:
edge(executeTool forwardTo compressHistory onCondition { historyIsTooLong() })
edge(compressHistory forwardTo sendToolResult)
edge(executeTool forwardTo sendToolResult onCondition { !historyIsTooLong() })
```

For `Concept`-based retrieval, custom strategies, and memory preservation, see `references/history-compression.md`.

## Best practices

- **Read before writing.** When the user asks about a Koog symbol or feature you're not certain about (especially `nodeLLM*`, `*Strategy`, `*StorageProvider`, exact streaming frame fields, or feature-config DSL names), fetch the relevant page from `https://docs.koog.ai/` first. The API surface is large and renames have happened.
- **Describe every tool parameter.** `@LLMDescription` on the function alone isn't enough — annotate each parameter.
- **Prefer primitive parameters.** `String`, `Int`, `Boolean`, enums. Pass complex objects as JSON strings only when you must; parse inside the tool.
- **Pick the right agent type.** Basic → graph only when you need branching, custom nodes, or persistence boundaries.
- **Cap iterations explicitly.** Default `maxIterations` is 50; set it lower (e.g. 10) for short tasks.
- **Never hardcode API keys.** Pull from `System.getenv(...)`.
- **Install features in the trailing lambda.** The Kotlin constructor's last parameter is `init: AIAgent.FeatureContext.() -> Unit = {}`.
- **`simple*Executor` for single-provider.** Use `MultiLLMPromptExecutor` only when you really need provider switching.
- **Routing is experimental** — `@OptIn(ExperimentalRoutingApi::class)` is required.
- **Side-effecting tools need rollback.** With Persistence, register inverses via `RollbackToolRegistry`.
- **For multiplatform code, avoid annotation-based tools.** Use `Tool<Args, Result>` / `SimpleTool<Args>`.
- **Structured-output failures: try `fixingParser` first.** Usually resolves transient JSON issues without redesign.
- **Compress eagerly.** Don't wait for token limits. Compress every N tool calls or between phases.
- **Read kotlinx.serialization errors as data-class problems.** Missing `@Serializable`, missing `@property:LLMDescription`, or non-serializable field types account for most "structured output failed" / "tool not called" issues.

## Common pitfalls

| Symptom | Likely cause |
|---|---|
| `Tool not found` or LLM ignores the tool | Tool wasn't added to the `ToolRegistry`; or `tool()` vs `tools()` confusion |
| LLM calls tool with wrong arg types | Missing `@LLMDescription` on parameters; use primitives; include example values in descriptions |
| `kotlinx.serialization` compile error | Args/Result class not `@Serializable`; missing serialization Gradle plugin |
| Java: "cannot override suspend execute" | Don't subclass Kotlin `Tool` from Java. Use `@Tool` on Java methods + reflection registration |
| Agent runs forever / hits 50 iterations | Tool result format confuses LLM; or strategy edge condition is too loose |
| Routing executor complains about experimental API | Add `@OptIn(ExperimentalRoutingApi::class)` |
| Structured output JSON parse failures | Add a `StructureFixingParser`; simplify schema; provide `examples = listOf(...)` |
| History keeps growing despite compression node | Compression edge condition never fires; check it with `prompt.messages.size`; ensure node is on the active path |
| Persistence rollback brings back stale data | Side effects weren't reversed — register matching tools in `RollbackToolRegistry` |
| Annotation-based tools don't work on non-JVM | Switch to `Tool<Args, Result>` / `SimpleTool<Args>` |

## References folder

- `references/java-interop.md` — Java builder API, translation rules, gotchas.
- `references/streaming.md` — full frame types, reasoning streams, Markdown streaming, parallel tool dispatch.
- `references/structured-output.md` — sealed polymorphism, schema generators, provider-specific config.
- `references/history-compression.md` — `Concept`/`FactType`, custom strategies, memory preservation.
- `references/persistence.md` — checkpoints, custom storage, rollback tools, execution points.

Read these before writing non-trivial code in their domains.

## Canonical docs (fetch when uncertain)

- Overview: https://docs.koog.ai/
- Quickstart: https://docs.koog.ai/quickstart/
- Agents: https://docs.koog.ai/agents/ — basic, graph, functional, planner subpages under it
- Prompts: https://docs.koog.ai/prompts/prompt-creation/
- Prompt executors: https://docs.koog.ai/prompts/prompt-executors/
- Tools overview: https://docs.koog.ai/tools-overview/
- Built-in tools: https://docs.koog.ai/built-in-tools/
- Annotation-based tools: https://docs.koog.ai/annotation-based-tools/
- Class-based tools: https://docs.koog.ai/class-based-tools/
- Predefined strategies: https://docs.koog.ai/predefined-agent-strategies/
- Custom strategy graphs: https://docs.koog.ai/custom-strategy-graphs/
- Pre-defined nodes: https://docs.koog.ai/nodes-and-components/
- Custom nodes: https://docs.koog.ai/custom-nodes/
- Subgraphs: https://docs.koog.ai/subgraphs-overview/
- Features: https://docs.koog.ai/features/
- Event handlers: https://docs.koog.ai/features/agent-event-handlers/
- Tracing: https://docs.koog.ai/features/tracing/
- Persistence: https://docs.koog.ai/features/agent-persistence/
- Structured output: https://docs.koog.ai/structured-output/
- Streaming API: https://docs.koog.ai/streaming-api/
- History compression: https://docs.koog.ai/history-compression/
- LLM parameters: https://docs.koog.ai/llm-parameters/
- Model capabilities: https://docs.koog.ai/model-capabilities/
- MCP integration: https://docs.koog.ai/model-context-protocol/
- Ktor / Spring Boot / Spring AI integrations: https://docs.koog.ai/ktor-plugin/, https://docs.koog.ai/spring-boot/, https://docs.koog.ai/spring-ai-integration/
- Testing agents: https://docs.koog.ai/testing/
- API reference (Dokka): https://api.koog.ai/

When in doubt about an exact signature, parameter name, or DSL field — fetch the matching URL above before producing code.
