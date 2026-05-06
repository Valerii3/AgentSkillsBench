package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

private val task14Model = LLModel(
    provider = LLMProvider.OpenAI,
    id = "koogbench-task14-mock",
    capabilities = listOf(
        LLMCapability.Temperature,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.OpenAIEndpoint.Responses,
    ),
    contextLength = 128_000,
    maxOutputTokens = 4_096,
)

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryProvider.fromProcess(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = task14Model,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
