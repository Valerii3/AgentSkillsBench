# Minimal Koog examples

## BASIC Kotlin agent with tools

```kotlin
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.llms.all.simpleOpenAIExecutor
import kotlinx.coroutines.runBlocking

@LLMDescription("Math tools.")
class MathTools : ToolSet {
    @Tool
    @LLMDescription("Adds two integers.")
    fun add(
        @LLMDescription("First integer") a: Int,
        @LLMDescription("Second integer") b: Int,
    ): String = (a + b).toString()
}

fun main() = runBlocking {
    val agent = AIAgent(
        promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a helpful assistant. Use tools when useful.",
        toolRegistry = ToolRegistry { tools(MathTools()) },
        maxIterations = 10,
    )

    println(agent.run("What is 42 + 58?"))
}
```

## Java builder style pattern

```java
var agent = AIAgent.builder()
    .promptExecutor(promptExecutor)
    .llmModel(model)
    .systemPrompt("You are a helpful assistant. Use tools when useful.")
    .toolRegistry(
        ToolRegistry.builder()
            .tools(new MyTools())
            .build()
    )
    .build();
```

## OpenTelemetry pattern

```kotlin
val agent = AIAgent(
    promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
    llmModel = OpenAIModels.Chat.GPT4oMini,
    systemPrompt = "You are a concise code assistant."
) {
    install(OpenTelemetry) {
        addSpanExporter(LoggingSpanExporter.create())
    }
}
```

## MCP registry pattern

```kotlin
val process = ProcessBuilder("npx", "@playwright/mcp@latest", "--port", "8931").start()
val toolRegistry = McpToolRegistryProvider.fromTransport(
    transport = McpToolRegistryProvider.defaultSseTransport("http://localhost:8931")
)

val agent = AIAgent(
    promptExecutor = simpleOpenAIExecutor(System.getenv("OPENAI_API_KEY")),
    llmModel = OpenAIModels.Chat.GPT4o,
    toolRegistry = toolRegistry,
)
```

Check current imports against the project’s Koog version before finalizing code.
