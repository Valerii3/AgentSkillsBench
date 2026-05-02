package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
data class Args(val transactionId: String)

class PaymentStatusTool : SimpleTool<Args>(
    Args.serializer(),
    "payment_status",
    "Lookup payment status by transaction id",
) {
    override suspend fun execute(args: Args): String {
        val status = when (args.transactionId) {
            "T1001" -> "Paid"
            "T1002" -> "Unpaid"
            "T1003" -> "Paid"
            "T1004" -> "Paid"
            "T1005" -> "Pending"
            else -> null
        }
        return if (status == null) {
            "Cannot find transaction ${args.transactionId}"
        } else {
            "Current state of the payment is: $status"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry()
    toolRegistry.add(PaymentStatusTool())

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a payment status assistant. Always call the payment_status tool to look up the transaction status using the provided transactionId, then answer the user with the status.",
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
