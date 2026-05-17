package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@Serializable
data class Args(
    @property:LLMDescription("The transaction ID to look up, for example T1001.")
    val transactionId: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val paymentStatusTool = PaymentStatusTool()
    val toolRegistry = ToolRegistry {
        tool(paymentStatusTool)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt =
            "Answer payment status questions by calling the payment_status tool with the transaction ID from the user request.",
        maxIterations = 3,
    ) {
        installExtraFeatures()
    }
}

private class PaymentStatusTool : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "payment_status",
    description = "Looks up the payment status for a transaction ID.",
) {
    override suspend fun execute(args: Args): String {
        val status = paymentStatuses[args.transactionId.uppercase()]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment with transaction ID ${args.transactionId}"
        }
    }
}
