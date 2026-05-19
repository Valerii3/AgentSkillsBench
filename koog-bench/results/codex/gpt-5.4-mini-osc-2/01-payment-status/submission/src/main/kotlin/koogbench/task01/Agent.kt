package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
@LLMDescription("Arguments for looking up the status of a payment by transaction ID.")
data class Args(val transactionId: String)

@LLMDescription("Looks up static payment status values by transaction ID.")
class PaymentStatusTools : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Returns the current payment status for a given transaction ID.")
    fun paymentStatus(
        @LLMDescription("Transaction identifier to look up.")
        args: Args,
    ): String {
        val status = STATUS_BY_TRANSACTION_ID[args.transactionId]
            ?: return "Cannot find transaction with ID ${args.transactionId}"

        return "Current state of the payment is: $status"
    }

    private companion object {
        val STATUS_BY_TRANSACTION_ID = mapOf(
            "T1001" to "Paid",
            "T1002" to "Unpaid",
            "T1003" to "Paid",
            "T1004" to "Paid",
            "T1005" to "Pending",
        )
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You answer questions about payment status by using the payment_status tool.",
        toolRegistry = toolRegistry,
        maxIterations = 3,
    ) {
        installExtraFeatures()
    }
}
