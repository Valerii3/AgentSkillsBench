package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private class PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "Looks up the payment status for a transaction ID.",
) {
    @Serializable
    data class Args(val transactionId: String)

    override suspend fun execute(args: Args): String {
        val normalizedId = args.transactionId.trim().uppercase()
        val status = paymentStatuses[normalizedId]

        return if (status == null) {
            "Cannot find transaction $normalizedId"
        } else {
            "Transaction $normalizedId status: $status"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PaymentStatusTool())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer payment status questions.
            Always identify the transaction ID in the user's request and call the payment_status tool exactly once before answering.
            Pass the transaction ID through the tool argument named transactionId.
            After the tool returns, reply in natural language.
            If the tool reports a known status, include both the transaction ID and the status in the answer.
            If the tool reports an unknown transaction, include the phrase "Cannot find" in the answer.
            Do not invent payment statuses and do not answer from memory.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
