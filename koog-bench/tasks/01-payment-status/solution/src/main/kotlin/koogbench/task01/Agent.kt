package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private data class Payment(
    val transactionId: String,
    val customerId: String,
    val paymentAmount: Double,
    val paymentDate: String,
    val paymentStatus: String,
)

private val payments = listOf(
    Payment("T1001", "C001", 125.50, "2021-10-05", "Paid"),
    Payment("T1002", "C002", 89.99, "2021-10-06", "Unpaid"),
    Payment("T1003", "C003", 120.00, "2021-10-07", "Paid"),
    Payment("T1004", "C002", 54.30, "2021-10-05", "Paid"),
    Payment("T1005", "C001", 210.20, "2021-10-08", "Pending"),
)

object PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "Get payment status of a transaction",
) {
    @Serializable
    data class Args(
        @property:LLMDescription("The transaction id.")
        val transactionId: String,
    )

    override suspend fun execute(args: Args): String {
        val tx = payments.firstOrNull { it.transactionId == args.transactionId }
        return if (tx != null) {
            "Current state of the payment is: ${tx.paymentStatus}"
        } else {
            "Cannot find a payment status for this transaction with id ${args.transactionId}"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tool(PaymentStatusTool) }
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a payment status assistant. Use the payment_status tool to look up transactions.",
        temperature = 0.0,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
