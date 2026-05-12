package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.mcp.feature.Mcp
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

/**
 * Builds a graph agent that exposes tools from the provided running MCP process.
 */
suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task14-mcp-local-tool") {
            system("You are a helpful assistant that may call tools when needed.")
        },
        maxAgentIterations = 10,
    )

    return AIAgent(executor, config) {
        installExtraFeatures()
        feature(Mcp) {
            stdio(stdioMcpProcess)
        }
    }
}
