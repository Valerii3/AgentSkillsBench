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

private object TransferHelperTool :
    SimpleTool<TransferHelperTool.Args>(
        Args.serializer(),
        name = "transfer_helper",
        description = "Tool for transfer-related operations",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Transfer details")
        val details: String = "",
    )

    override suspend fun execute(args: Args): String = "Transfer tool ready."
}

private object AnalyticsHelperTool :
    SimpleTool<AnalyticsHelperTool.Args>(
        Args.serializer(),
        name = "analytics_helper",
        description = "Tool for transaction analytics",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Analytics query")
        val query: String = "",
    )

    override suspend fun execute(args: Args): String = "Analytics tool ready."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You handle banking transfers. Use transfer tools when needed.",
        temperature = 0.0,
        toolRegistry = ToolRegistry { tool(TransferHelperTool) },
    )

    val analysisAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You analyze user transactions and spending.",
        temperature = 0.0,
        toolRegistry = ToolRegistry { tool(AnalyticsHelperTool) },
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tool(
                transferAgentService.createAgentTool(
                    agentName = "transferMoney",
                    agentDescription = "Transfers money for the user",
                    inputDescription = "Transfer request",
                ),
            )
            tool(
                analysisAgentService.createAgentTool(
                    agentName = "analyzeTransactions",
                    agentDescription = "Analyzes user transactions",
                    inputDescription = "Analytics request",
                ),
            )
        },
        systemPrompt = "Pick the right sub-agent for the user's banking request.",
    ) {
        installExtraFeatures()
    }
}
