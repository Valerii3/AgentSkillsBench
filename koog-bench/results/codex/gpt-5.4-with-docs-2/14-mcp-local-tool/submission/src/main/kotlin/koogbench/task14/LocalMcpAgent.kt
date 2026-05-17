package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val AGENT_NAME = "koogbench-task14-local-mcp"
private const val AGENT_VERSION = "1.0.0"

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromTransport(
        transport = McpToolRegistryProvider.defaultStdioTransport(stdioMcpProcess),
        name = AGENT_NAME,
        version = AGENT_VERSION,
    )

    val agentConfig = AIAgentConfig(
        prompt = prompt("task14-local-mcp-agent") {
            system(
                "You are a helpful assistant. Use available MCP tools when needed and return the final answer plainly."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        agentConfig = agentConfig,
        installFeatures = installExtraFeatures,
    )
}
