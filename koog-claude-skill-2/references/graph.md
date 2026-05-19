# GRAPH agent

Use **GRAPH** when the agent needs explicit nodes, edges, loops, or durable state transitions. The strategy is built with the `strategy { … }` DSL: each step is a named node, and control flow is an explicit edge with optional condition or transform.

## When to choose

- The user asks for graph-based agents, nodes, edges, state machines, or workflows.
- The agent must loop through tools until a condition is met.
- Different branches need different tool sets, models, or prompts (use **subgraphs**).
- The workflow needs checkpoints, resume, persistence, or inspectable transitions.
- Control flow is complex enough that `functionalStrategy` would become hard to read.
- Don't reach for GRAPH just because the user says "multi-step" — FUNCTIONAL is often enough.

## Shape

```kotlin
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*

val strategy = strategy<String, String>("workflow") {
    // nodeStart and nodeFinish are built-in
    val callLLM by nodeLLMRequest()
    val execTool by nodeExecuteTool()
    val sendResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo callLLM)
    edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
    edge(callLLM forwardTo execTool onToolCall { true })
    edge(execTool forwardTo sendResult)
    edge(sendResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendResult forwardTo execTool onToolCall { true })
}

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    strategy = strategy,
    toolRegistry = toolRegistry,
    maxIterations = 20,
) {
    // install persistence/tracing when needed
}
```

## Nodes (most common)

| Node | Purpose |
|---|---|
| `nodeLLMRequest()` | Standard LLM request; output is text or a tool call. |
| `nodeLLMRequestMultiple()` | Multiple responses; used with parallel tool execution. |
| `nodeLLMRequestStreaming()` | Streams responses as `Flow<StreamFrame>`. |
| `nodeLLMRequestStructured<T>()` | Typed structured output via `JsonStructure` + optional `StructureFixingParser`. |
| `nodeExecuteTool()` | Run a single tool call. |
| `nodeExecuteMultipleTools(parallel = true)` | Run several tool calls (optionally in parallel). |
| `nodeLLMSendToolResult()` | Send tool result(s) back to the LLM. |
| `nodeLLMSendMultipleToolResults()` | Multi-result variant. |
| `nodeAppendPrompt { … }` / `nodeUpdatePrompt { … }` | Mutate the prompt mid-flow. |
| `nodeLLMCompressHistory()` | Summarise/compress prompt history. |
| `node<In, Out> { input -> … }` | Custom Kotlin step with full agent context. |
| `nodeDoNothing()` | Pass-through. |

Force-tool variants are also available: `nodeLLMSendMessageForceOneTool(tool = …)`, `nodeLLMSendMessageOnlyCallingTools()`.

## Edges

```kotlin
// Unconditional
edge(nodeA forwardTo nodeB)

// Branch on assistant message vs. tool call
edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
edge(callLLM forwardTo execTool   onToolCall { true })

// Branch on a specific tool
edge(callLLM forwardTo execTool onToolCall(myTool))
edge(callLLM forwardTo fallback onToolNotCalled(myTool))

// Custom predicate on the node's output
edge(classify forwardTo handleA onCondition { it.type == "A" })

// Transform output before passing to next node
edge(structured forwardTo nodeFinish
        onCondition { it.isSuccess }
        transformed { it.getOrThrow().data })
```

Conditions evaluate **against the source node's output**; transforms run after the condition passes.

## Subgraphs (isolated sections)

Use a subgraph when a region of the flow needs its own tool set, model, or prompt. Subgraphs are first-class steps and chain like nodes.

```kotlin
import ai.koog.agents.ext.agent.subgraphWithTask

val strategy = strategy<String, String>("research-then-plan") {
    val research by subgraph<String, String>(
        name = "research",
        tools = listOf(WebSearchTool())
    ) {
        val callLLM by nodeLLMRequest()
        val execTool by nodeExecuteTool()
        val sendResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo callLLM)
        edge(callLLM forwardTo execTool onToolCall { true })
        edge(execTool forwardTo sendResult)
        edge(sendResult forwardTo execTool onToolCall { true })
        edge(callLLM forwardTo nodeFinish onAssistantMessage { true })
        edge(sendResult forwardTo nodeFinish onAssistantMessage { true })
    }

    val plan by subgraphWithTask<String, String>(
        tools = listOf(),
        llmModel = OpenAIModels.Chat.GPT4o     // model override for this subgraph
    ) { research ->
        "You are a planner. Build a step-by-step plan from this research:\n$research"
    }

    nodeStart then research then plan then nodeFinish
}
```

Useful subgraph variants:

- `subgraphWithTask(...) { input -> "task description" }` — wraps a chunk of work with its own prompt.
- `subgraphWithVerification(...)` — adds an LLM-as-judge approve/reject step (`CriticResult<T>`).
- `subgraphWithRetry(maxRetries, action, decide, …)` — retry with custom decision logic.

## Parallel execution

Run nodes concurrently and merge:

```kotlin
val best by parallel<String, Int>(nodeCalcTokens, nodeCalcWords, nodeCalcChars) {
    selectByMax { it }   // also: selectBy { … }, selectByIndex { … }, fold(initial) { acc, v -> … }
}

edge(nodeStart forwardTo best)
edge(best forwardTo nodeFinish transformed { "Best: $it" })
```

## Tool selection per subgraph

```kotlin
val sg by subgraph<String, String>(
    toolSelectionStrategy = ToolSelectionStrategy.Required,  // Auto | Required | None | Parallel
    tools = listOf(myTool),
) { /* ... */ }
```

## Common patterns

### Loop with history trimming

```kotlin
val trim by node<ReceivedToolResult, ReceivedToolResult> { result ->
    llm.writeSession { trimHistory(keepLast = 10) }
    result
}

edge(execTool forwardTo trim)
edge(trim forwardTo sendResult)
```

### Conditional routing between subgraphs

```kotlin
edge(nodeStart forwardTo classify)
edge(classify forwardTo handleA onCondition { it.type == "A" })
edge(classify forwardTo handleB onCondition { it.type == "B" })
edge(handleA forwardTo nodeFinish)
edge(handleB forwardTo nodeFinish)
```

### Structured output with fallback

```kotlin
val structured by nodeLLMRequestStructured<MyData>(
    examples = listOf(MyData(...)),
    fixingParser = StructureFixingParser(fixingModel = cheapModel, retries = 2),
)

edge(nodeStart forwardTo structured)
edge(structured forwardTo nodeFinish onCondition { it.isSuccess } transformed { it.getOrThrow().data })
edge(structured forwardTo fallback   onCondition { it.isFailure })
```

## Guidance

- Give every node one responsibility; keep names verb-like (`classify`, `execTool`, `sendResult`).
- Make every loop's exit condition explicit on an edge, not implicit in a node.
- Add tracing early when debugging graph transitions — see [tracing.md](tracing.md).
- Add persistence when the workflow must survive crashes, restarts, or long pauses — see [persistence.md](persistence.md).
- Use subgraphs to isolate tool sets, model overrides, and retry/verification policies.
- Prefer parallel tool execution (`nodeExecuteMultipleTools(parallel = true)`) when tool calls are independent.
