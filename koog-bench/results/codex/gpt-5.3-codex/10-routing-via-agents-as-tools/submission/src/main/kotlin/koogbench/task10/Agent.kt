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
        description = "Helper tool for transfer-related requests",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Free-form transfer details")
        val details: String = "",
    )

    override suspend fun execute(args: Args): String = "Transfer helper completed."
}

private object AnalyticsHelperTool :
    SimpleTool<AnalyticsHelperTool.Args>(
        Args.serializer(),
        name = "analytics_helper",
        description = "Helper tool for transaction analytics",
    ) {
    @Serializable
    data class Args(
        @property:LLMDescription("Free-form analytics query")
        val query: String = "",
    )

    override suspend fun execute(args: Args): String = "Analytics helper completed."
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a banking transfer specialist. Handle money transfer requests.",
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(TransferHelperTool)
        },
    )

    val analysisAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a banking analytics specialist. Answer transaction analytics questions.",
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(AnalyticsHelperTool)
        },
    )

    val classifierAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = buildString {
            appendLine("You are a banking request router.")
            appendLine("For sending/moving money, call transferMoney.")
            appendLine("For spending or transaction analysis, call analyzeTransactions.")
            appendLine("Always call exactly one of these tools.")
        },
        toolRegistry = ToolRegistry {
            tool(
                transferAgentService.createAgentTool(
                    agentName = "transferMoney",
                    agentDescription = "Route transfer requests to a transfer specialist.",
                    inputDescription = "A user request about sending or transferring money.",
                ),
            )
            tool(
                analysisAgentService.createAgentTool(
                    agentName = "analyzeTransactions",
                    agentDescription = "Route analytics requests to a transaction analyst.",
                    inputDescription = "A user request about spending or transaction analysis.",
                ),
            )
        },
    ) {
        installExtraFeatures()
    }

    return classifierAgent
}
