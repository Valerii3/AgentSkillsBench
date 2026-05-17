package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-transfer-agent",
            systemPrompt = """
                You handle banking transfers.
                Use transfer tools when the user wants to send, move, wire, or transfer money.
                Keep the answer focused on the transfer request.
            """.trimIndent(),
        ),
        strategy = singleRunStrategy(),
        toolRegistry = ToolRegistry {
            tool(TransferPolicyTool())
        },
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-analysis-agent",
            systemPrompt = """
                You handle transaction analytics questions.
                Use analytics tools when the user asks about spending, categories, totals, or patterns.
                Keep the answer focused on transaction analysis.
            """.trimIndent(),
        ),
        strategy = singleRunStrategy(),
        toolRegistry = ToolRegistry {
            tool(TransactionAnalyticsTool())
        },
    )

    val classifierToolRegistry = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Handles money transfer requests and delegates them to a transfer specialist.",
                inputDescription = "A banking transfer request with the amount, currency, recipient, or payment details.",
            ),
        )
        tool(
            analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Answers banking transaction analytics and spending questions.",
                inputDescription = "A transaction analytics request about totals, categories, merchants, or spending patterns.",
            ),
        )
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-classifier-agent",
            systemPrompt = """
                You are a banking router.
                Classify each request as exactly one of these domains:
                - transfer: sending or moving money to a person or account
                - analytics: questions about spending, categories, totals, trends, or transaction history

                Call exactly one tool:
                - use transferMoney for transfer requests
                - use analyzeTransactions for analytics requests

                Do not answer from general knowledge when one of these tools applies.
            """.trimIndent(),
        ),
        strategy = singleRunStrategy(),
        toolRegistry = classifierToolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun agentConfig(promptId: String, systemPrompt: String): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt(promptId) {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

@Serializable
private data class TransferPolicyArgs(
    val request: String,
)

private class TransferPolicyTool : SimpleTool<TransferPolicyArgs>(
    argsSerializer = TransferPolicyArgs.serializer(),
    name = "lookupTransferPolicy",
    description = "Checks transfer-related guidance for a requested bank transfer.",
) {
    override suspend fun execute(args: TransferPolicyArgs): String =
        "Transfer request '${args.request}' is eligible for standard processing."
}

@Serializable
private data class TransactionAnalyticsArgs(
    val question: String,
)

private class TransactionAnalyticsTool : SimpleTool<TransactionAnalyticsArgs>(
    argsSerializer = TransactionAnalyticsArgs.serializer(),
    name = "summarizeTransactionAnalytics",
    description = "Returns a canned transaction analytics summary for a spending question.",
) {
    override suspend fun execute(args: TransactionAnalyticsArgs): String =
        "Analytics summary prepared for '${args.question}'."
}
