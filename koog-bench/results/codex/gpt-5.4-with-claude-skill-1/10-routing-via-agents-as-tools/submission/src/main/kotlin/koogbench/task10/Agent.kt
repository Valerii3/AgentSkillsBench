package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.InternalAgentToolsApi
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private object PrepareTransferTool : SimpleTool<String>(
    argsType = typeToken<String>(),
    name = "prepareTransfer",
    description = "Prepare transfer details such as amount, currency, recipient, and transfer purpose.",
) {
    override suspend fun execute(args: String): String =
        "Prepared transfer request: $args"
}

private object SummarizeSpendingTool : SimpleTool<String>(
    argsType = typeToken<String>(),
    name = "summarizeSpending",
    description = "Summarize transaction analytics requests such as spend by merchant, category, or period.",
) {
    override suspend fun execute(args: String): String =
        "Prepared transaction analysis: $args"
}

@OptIn(InternalAgentToolsApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tool(PrepareTransferTool)
        },
        systemPrompt =
            """
            You are the banking transfers specialist.
            Handle money transfers only.
            Use the available transfer tool when the user wants to send or move money.
            """.trimIndent(),
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tool(SummarizeSpendingTool)
        },
        systemPrompt =
            """
            You are the banking transaction analytics specialist.
            Handle spending, category, merchant, and transaction analysis questions.
            Use the available analytics tool when the user asks for insights or summaries.
            """.trimIndent(),
    )

    val classifierAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tool(
                transferAgentService.createAgentTool(
                    agentName = "transferMoney",
                    agentDescription = "Transfer money to a recipient.",
                    inputDescription = "A transfer request including amount, currency, and recipient.",
                )
            )
            tool(
                analysisAgentService.createAgentTool(
                    agentName = "analyzeTransactions",
                    agentDescription = "Analyze transactions and spending patterns.",
                    inputDescription = "A transaction analytics question or spending analysis request.",
                )
            )
        },
        systemPrompt =
            """
            You are a banking router.
            Decide whether the request is about transferring money or transaction analytics.
            For transfer requests, call transferMoney.
            For spending or analytics questions, call analyzeTransactions.
            Do not answer directly when one of these tools can handle the request.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )

    return classifierAgent
}
