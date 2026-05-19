package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.ext.agent.singleRunStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create MCP transport and tool registry from the stdio process
    val transport = McpToolRegistryProvider.defaultStdioTransport(stdioMcpProcess)

    val toolRegistry = McpToolRegistryProvider.fromTransport(
        transport = transport,
        serverInfo = McpServerInfo(url = "local://stdio-mcp")
    )

    // Get default model from the executor's client
    val defaultModel = when (val client = executor.llmClient) {
        is ai.koog.prompt.executor.clients.openrouter.OpenRouterLLMClient ->
            ai.koog.prompt.executor.clients.openrouter.OpenRouterModels.GPT4o
        is ai.koog.prompt.executor.clients.openai.OpenAILLMClient ->
            ai.koog.prompt.executor.clients.openai.OpenAIModels.Chat.GPT4o
        is ai.koog.prompt.executor.clients.anthropic.AnthropicLLMClient ->
            ai.koog.prompt.executor.clients.anthropic.AnthropicModels.Claude3Dot5Sonnet
        else -> {
            // Fallback: generic LLModel for mocked executors
            LLModel(
                provider = LLMProvider.OpenAI,
                id = "gpt-4o",
                capabilities = listOf(
                    ai.koog.prompt.llm.LLMCapability.Completion,
                    ai.koog.prompt.llm.LLMCapability.Temperature,
                    ai.koog.prompt.llm.LLMCapability.Tools
                ),
                contextLength = 128000L,
                maxOutputTokens = 4096L
            )
        }
    }

    // Build and return the agent
    return AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful assistant that uses available tools to help the user.",
        maxIterations = 5,
        installFeatures = installExtraFeatures
    )
}
