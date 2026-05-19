# Tools

BASIC, GRAPH, and FUNCTIONAL agents support tools.

Prefer annotation-based tools for most user requests:

```kotlin
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet

@LLMDescription("Tools for <domain>.")
class MyToolSet : ToolSet {
    @Tool
    @LLMDescription("Explain what this tool does and when to use it.")
    fun myTool(
        @LLMDescription("Describe the input for the LLM.") input: String
    ): String {
        return "Result"
    }

    @Tool(customName = "customToolName")
    @LLMDescription("Explain the custom tool.")
    fun anotherTool(): String = "Result"
}
```

Register related tools together:

```kotlin
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.tools

val toolRegistry = ToolRegistry {
    tools(MyToolSet().asTools())
}
```

## Guidance

- Use one `ToolSet` per domain capability: files, database reads, payments, calendar, etc.
- Tool names should be action-oriented and stable.
- Tool descriptions should say when to use the tool, not just what it returns.
- Parameters need descriptions, especially IDs, units, time zones, currencies, or user-visible side effects.
- Return compact structured text or JSON-like strings when the agent must reason over the result.
- Separate read-only and write/action tools when safety matters.

## References

- Annotation-based tools: https://docs.koog.ai/annotation-based-tools/
- MCP tools: https://docs.koog.ai/model-context-protocol/
