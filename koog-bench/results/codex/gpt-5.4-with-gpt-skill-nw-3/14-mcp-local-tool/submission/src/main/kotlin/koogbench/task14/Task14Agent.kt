package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(stdioMcpProcess)

    val agentConfig = benchAgentConfigWithRealModel(
        systemPrompt =
            """
            You are a tool-using assistant.
            Use the available MCP tools when they are needed to answer the user.
            After receiving tool results, return a concise final answer for the user.
            """.trimIndent(),
        maxIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
