# Tools

BASIC, GRAPH, and FUNCTIONAL agents support tools.

Prefer a `ToolSet` per domain capability and annotate tools clearly. Descriptions are part of the LLM interface, so they should explain when to use the tool, inputs, units, side effects, and result format.

```kotlin
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

@LLMDescription("Tools for <domain>.")
class MyToolSet : ToolSet {
    @Tool
    @LLMDescription("Use when the agent needs <capability>. Returns <format>.")
    fun myTool(
        @LLMDescription("Input description, including units or constraints.") input: String,
    ): String {
        return "Result"
    }

    @Tool(customName = "customToolName")
    @LLMDescription("Use when <specific condition>.")
    fun anotherTool(): String = "Result"
}
```

Register related tools together:

```kotlin
val toolRegistry = ToolRegistry {
    tools(MyToolSet())
}
```

## Guidance

- Separate read-only tools from write/action tools when safety matters.
- Use stable, action-oriented tool names.
- Return compact structured text when the agent must reason over the result.
- Validate inputs inside the tool; do not rely only on LLM instructions.
- Add timeouts/retries around network, file, database, and subprocess calls.
