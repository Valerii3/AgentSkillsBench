package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentSimpleStrategies
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.fromProcess
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.modelcontextprotocol.kotlin.sdk.types.Implementation

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(
        stdioMcpProcess,
        Implementation("koogbench-task14", "1.0.0"),
    )

    val agentConfig = AIAgentConfig.withSystemPrompt(
        "Use the available MCP tools when they help answer the user.",
        OpenAIModels.Chat.GPT4oMini,
        "koogbench-task14",
        8,
    )

    return AIAgent(
        executor,
        agentConfig,
        AIAgentSimpleStrategies.singleRunStrategy(),
        toolRegistry,
        "koogbench-task14-agent",
        installExtraFeatures,
    )
}
