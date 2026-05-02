package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
private data class TransferToolArgs(
    @property:LLMDescription("Transfer note or purpose")
    val purpose: String = "",
)

private class TransferTool : SimpleTool<TransferToolArgs>(
    TransferToolArgs.serializer(),
    name = "transferHelper",
    description = "Helps with banking transfers",
) {
    override suspend fun execute(args: TransferToolArgs): String = "transfer ok"
}

@Serializable
private data class AnalyticsToolArgs(
    @property:LLMDescription("Analytics question or filter")
    val query: String = "",
)

private class AnalyticsTool : SimpleTool<AnalyticsToolArgs>(
    AnalyticsToolArgs.serializer(),
    name = "analyticsHelper",
    description = "Helps analyze transactions",
) {
    override suspend fun execute(args: AnalyticsToolArgs): String = "analytics ok"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You handle transfers. Use the transfer helper when needed.",
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(TransferTool())
        },
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You analyze transactions. Use the analytics helper when needed.",
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(AnalyticsTool())
        },
    )

    val classifierAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = buildString {
            appendLine("You are a banking router.")
            appendLine("If the user wants to move money, call transferMoney.")
            appendLine("If the user asks about spending, categories, or transaction summaries, call analyzeTransactions.")
            appendLine("Use exactly one tool that matches the request.")
        },
        toolRegistry = ToolRegistry {
            tool(
                transferAgentService.createAgentTool(
                    agentName = "transferMoney",
                    agentDescription = "Routes money transfer requests to a transfer specialist.",
                    inputDescription = "A user request about sending or transferring money.",
                ),
            )
            tool(
                analysisAgentService.createAgentTool(
                    agentName = "analyzeTransactions",
                    agentDescription = "Routes transaction analysis questions to an analytics specialist.",
                    inputDescription = "A user request about spending, categories, or transaction analytics.",
                ),
            )
        },
    ) {
        installExtraFeatures()
    }

    return classifierAgent
}
