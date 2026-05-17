package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(process = stdioMcpProcess)

    return AIAgent(
        executor = executor,
        systemPrompt = "You are a helpful assistant with access to MCP tools. Use the tools when they are useful and return the final answer to the user.",
        llmModel = OpenAIModels.Chat.GPT4o,
        toolRegistry = toolRegistry,
        maxIterations = 20,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
