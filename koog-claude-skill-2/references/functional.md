# FUNCTIONAL agent

Use **FUNCTIONAL** when the user needs custom strategy logic but does not need a full graph/state-machine. The flow is expressed as plain Kotlin inside a `functionalStrategy` block — ideal for fixed pipelines, light branching, and explicit tool loops.

## When to choose

- The user describes a fixed flow such as classify → retrieve → verify → answer.
- Different steps need different prompts or constraints.
- Tool calls should be limited to specific steps.
- The user asks for `functionalStrategy` or strategy-level customization.
- Prefer FUNCTIONAL over GRAPH when the flow is mostly linear with light branching.

## Shape

```kotlin
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.dsl.builder.functionalStrategy

val strategy = functionalStrategy<String, String> { input ->
    // `this` is AIAgentFunctionalContext — all helpers below come from it
    var responses = requestLLMMultiple(input)

    // Tool-calling loop: keep going while the LLM wants to call tools
    while (responses.containsToolCalls()) {
        val pendingCalls = extractToolCalls(responses)
        val results = executeMultipleTools(pendingCalls)
        responses = sendMultipleToolResults(results)
    }

    responses.single().asAssistantMessage().content
}

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    strategy = strategy,
    toolRegistry = toolRegistry,
    systemPrompt = "You are a helpful assistant.",
    maxIterations = 10,
)
```

The generic parameters of `functionalStrategy<Input, Output>` set the agent's input/output types.

## Add tools

Tools work the same as in a BASIC agent — annotate a `ToolSet`, register it, then pass the registry to `AIAgent`. The `functionalStrategy` block calls them via `executeMultipleTools` / `sendMultipleToolResults`.

```kotlin
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools

@LLMDescription("Tools for performing math operations")
class MathTools : ToolSet {
    @Tool
    @LLMDescription("Multiplies two numbers and returns the result")
    fun multiply(
        @LLMDescription("First factor") a: Int,
        @LLMDescription("Second factor") b: Int,
    ): Int = a * b
}

val toolRegistry = ToolRegistry { tools(MathTools()) }

val mathAgent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    strategy = strategy,        // the functionalStrategy from above
    toolRegistry = toolRegistry,
)

// runBlocking { mathAgent.run("Multiply 3 by 4, then multiply the result by 5.") }
```

## Helpers inside `functionalStrategy`

The functional context exposes helpers that mirror the graph nodes:

| Helper | Purpose |
|---|---|
| `requestLLM(input)` | Single LLM response (string in / `Message.Response` out). |
| `requestLLMMultiple(input)` | Multiple responses, used for parallel tool-call loops. |
| `containsToolCalls(responses)` | True if any response is a tool call. |
| `extractToolCalls(responses)` | Get the pending `Message.Tool.Call`s. |
| `executeMultipleTools(calls)` | Run them via the agent's tool registry. |
| `sendMultipleToolResults(results)` | Send tool results back to the LLM, get next responses. |
| `requestLLMStructured<T>(input)` | Typed structured output. |
| `compressHistory(...)` | Summarise prompt history when it grows. |

## Multi-step example (classify → answer)

```kotlin
val strategy = functionalStrategy<String, String> { input ->
    // Step 1: classify
    val category = requestLLM("Classify this request as 'math' or 'chat': $input")
        .asAssistantMessage().content.trim().lowercase()

    // Step 2: branch
    if (category == "math") {
        var responses = requestLLMMultiple(input)
        while (responses.containsToolCalls()) {
            val results = executeMultipleTools(extractToolCalls(responses))
            responses = sendMultipleToolResults(results)
        }
        responses.single().asAssistantMessage().content
    } else {
        requestLLM(input).asAssistantMessage().content
    }
}
```

## Guidance

- Keep each step small and named by intent (`classify`, `retrieve`, `composeAnswer`).
- Limit tool use to the step that needs it — don't run the tool loop in steps that should answer directly.
- Prefer FUNCTIONAL over GRAPH for mostly-linear flows; jump to GRAPH only when control flow becomes hard to read.
- Don't add features automatically; only install what's explicitly requested.
- Always set `maxIterations` when a tool-calling loop is present.
