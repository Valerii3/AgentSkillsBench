package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt =
            """
            You answer payment status questions.
            Always call the payment_status tool when the user asks about a transaction ID.
            Return the tool result to the user without inventing extra facts.
            """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}

@Serializable
data class Args(
    @LLMDescription("Transaction identifier such as T1001")
    val transactionId: String,
)

@LLMDescription("Looks up the current payment state for a transaction ID.")
class PaymentStatusTools : ToolSet {
    private val paymentStatuses =
        mapOf(
            "T1001" to "Paid",
            "T1002" to "Unpaid",
            "T1003" to "Paid",
            "T1004" to "Paid",
            "T1005" to "Pending",
        )

    @Tool(customName = "payment_status")
    @LLMDescription("Returns the payment status for the provided transaction ID.")
    fun paymentStatus(
        @LLMDescription("Arguments containing the transaction ID to look up")
        args: Args,
    ): String {
        val status = paymentStatuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment with transaction ID ${args.transactionId}"
        }
    }
}
