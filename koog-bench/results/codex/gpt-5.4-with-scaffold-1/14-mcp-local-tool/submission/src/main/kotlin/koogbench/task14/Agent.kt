package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport
import kotlinx.io.asSink
import kotlinx.io.asSource

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transport = StdioClientTransport(
        input = stdioMcpProcess.inputStream.asSource(),
        output = stdioMcpProcess.outputStream.asSink(),
        error = stdioMcpProcess.errorStream.asSource(),
    )

    val toolRegistry = McpToolRegistryProvider.fromTransport(
        transport = transport,
        serverInfo = McpServerInfo(command = null, url = null),
    )

    val agentConfig = AIAgentConfig(
        prompt = prompt("task14-mcp-local-tool") {
            system(
                "Use the available MCP tools when they are needed. " +
                    "After receiving tool results, answer the user directly."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
