package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(stdioMcpProcess)

    val agentConfig = AIAgentConfig(
        prompt = prompt("task14-local-mcp") {
            system(
                "You are a helpful assistant. Use the available MCP tools when needed " +
                    "and return the final answer after tool results are available.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
