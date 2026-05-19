package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo
import ai.koog.agents.ext.agent.singleRunStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLMCapability

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create MCP tool registry from the stdio process
    val transport = McpToolRegistryProvider.defaultStdioTransport(stdioMcpProcess)
    val toolRegistry = McpToolRegistryProvider.fromTransport(
        transport = transport,
        serverInfo = McpServerInfo(url = "local-stdio-mcp")
    )

    // Create a dummy model object for the AIAgent constructor.
    // The provided executor is pre-configured and will be used for actual LLM interaction.
    val model = LLModel(
        provider = LLMProvider.OpenRouter,
        id = "mcp-agent",
        capabilities = listOf(LLMCapability.Completion),
        contextLength = 1000L
    )

    // Build the agent with MCP tools
    val agent = AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures
    )

    return agent
}
