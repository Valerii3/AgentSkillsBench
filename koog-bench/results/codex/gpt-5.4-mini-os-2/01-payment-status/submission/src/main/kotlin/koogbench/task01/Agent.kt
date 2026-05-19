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

@Serializable
@LLMDescription("Arguments for looking up the status of a payment transaction.")
data class Args(
    @property:LLMDescription("The transaction identifier to look up.")
    val transactionId: String,
)

public class PaymentStatusTools : ToolSet {
    private val paymentStatuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool(customName = "payment_status")
    fun paymentStatus(args: Args): String {
        val status = paymentStatuses[args.transactionId]
            ?: return "Cannot find payment status for transactionId=${args.transactionId}"

        return "Current state of the payment is: $status"
    }
}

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
        toolRegistry = toolRegistry,
        systemPrompt = "You are a payment assistant. Use the payment_status tool to look up a transaction by its ID and answer with the payment status.",
    ) {
        installExtraFeatures()
    }
}
