package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a helpful assistant.
            Use the available MCP tools when they are relevant to the user's request.
            After receiving tool results, answer the user directly and concisely.
        """.trimIndent(),
        maxIterations = 20,
    ) {
        installExtraFeatures()
    }
}
