package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.mcp.McpFeature
import ai.koog.agents.features.mcp.config.McpStdioConfig
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.create(executor) {
        install(McpFeature) {
            addStdioMcpServer(McpStdioConfig(process = stdioMcpProcess))
        }
        installExtraFeatures()
    }
}
