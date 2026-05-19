# Functional strategy

A `functionalStrategy` is plain Kotlin around LLM and tool calls — ideal for fixed pipelines, light branching, and explicit tool loops where a full graph DSL would be overkill.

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
)
```

The generic parameters of `functionalStrategy<Input, Output>` set the agent's input/output types.

## Add tools

Tools work the same as in a BASIC agent — annotate a `ToolSet`, register it, then pass the registry to `AIAgent`. The `functionalStrategy` block calls them via `executeMultipleTools` / `sendMultipleToolResults`.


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

## Guidance

- Keep each step small and named by intent (`classify`, `retrieve`, `composeAnswer`).
- Limit tool use to the step that needs it — don't run the tool loop in steps that should answer directly.
- Prefer FUNCTIONAL over GRAPH for mostly-linear flows; jump to GRAPH only when control flow becomes hard to read.
- Don't add features automatically; only install what's explicitly requested.
