package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.mcp.config.McpFeatureConfig
import ai.koog.agents.features.mcp.feature.McpFeature
import ai.koog.agents.features.mcp.transport.StdioMcpTransport
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>()
        .executor(executor)
        .config(AIAgentConfig(
            prompt = prompt("agent") { system("You are a helpful assistant.") },
            model = executor.model,
        ))
        .features { featureContext ->
            val mcpConfig = McpFeatureConfig {
                server("stdio") {
                    transport = StdioMcpTransport(stdioMcpProcess)
                }
            }
            featureContext.install(McpFeature, mcpConfig)
            installExtraFeatures(featureContext)
        }
        .build()
}
