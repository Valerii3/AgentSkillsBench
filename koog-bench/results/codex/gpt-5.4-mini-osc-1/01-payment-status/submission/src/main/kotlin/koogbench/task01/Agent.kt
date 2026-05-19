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
@LLMDescription("Arguments for payment status lookup")
data class Args(val transactionId: String)

@LLMDescription("Lookup the current payment state for a transaction")
class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Returns the current payment status for the given transaction ID")
    fun paymentStatus(args: Args): String {
        val status = when (args.transactionId) {
            "T1001" -> "Paid"
            "T1002" -> "Unpaid"
            "T1003" -> "Paid"
            "T1004" -> "Paid"
            "T1005" -> "Pending"
            else -> null
        }

        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment status for transaction ${args.transactionId}"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusToolSet().asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You help users by looking up payment status with the payment_status tool.",
        toolRegistry = toolRegistry,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
