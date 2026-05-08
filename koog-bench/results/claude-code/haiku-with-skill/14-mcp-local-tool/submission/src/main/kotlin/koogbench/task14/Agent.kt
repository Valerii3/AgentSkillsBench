package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo
import ai.koog.agents.mcp.transport.StdioMcpTransport
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create the MCP transport using the provided stdio process
    val transport = StdioMcpTransport(stdioMcpProcess)

    // Get tool registry from the MCP transport
    val toolRegistry = McpToolRegistryProvider.fromTransport(
        transport = transport,
        serverInfo = McpServerInfo(url = "stdio://local")
    )

    // Create an agent config with a mocked model for testing
    val agentConfig = AIAgentConfig(
        prompt = prompt("mcp-agent") { system("You are a helpful assistant with MCP tools available.") },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 20
    )

    // Create and return the agent with MCP tools and install extra features
    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures
    )
}
