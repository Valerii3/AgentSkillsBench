# MCP

Use MCP when tools come from an MCP server rather than a local annotation-based `ToolSet`.

```kotlin
import ai.koog.agents.mcp.McpToolRegistryProvider

// SSE transport
val toolRegistry = McpToolRegistryProvider.fromSseUrl("http://localhost:8931/sse")

val agent = AIAgent(
    promptExecutor = executor,
    llmModel = model,
    toolRegistry = toolRegistry,   // MCP tools are used like any other tools
)
```

## Guidance

- Use MCP for cross-process or third-party tool servers; keep first-party tools as annotated `ToolSet`s.
- Combine MCP and local tools in one `ToolRegistry` when both are needed.
- Pin the MCP server version your agent expects; tool schemas can change.
- Treat MCP servers as untrusted: validate critical inputs/outputs in your own code.
