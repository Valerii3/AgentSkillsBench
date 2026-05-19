package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val llmModel = executor.models().firstOrNull()
        ?: error("PromptExecutor did not expose any available models")

    val toolRegistry = McpToolRegistryProvider.fromProcess(stdioMcpProcess)

    return AIAgent(
        executor = executor,
        llmModel = llmModel,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
