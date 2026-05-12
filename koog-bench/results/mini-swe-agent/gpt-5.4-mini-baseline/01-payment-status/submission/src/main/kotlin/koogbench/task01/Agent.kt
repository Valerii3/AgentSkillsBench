package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.openai.OpenAIModels
import kotlinx.serialization.Serializable

@Serializable
data class Args(val transactionId: String)

private fun statusFor(transactionId: String): String? = when (transactionId) {
    "T1001" -> "Paid"
    "T1002" -> "Unpaid"
    "T1003" -> "Paid"
    "T1004" -> "Paid"
    "T1005" -> "Pending"
    else -> null
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry()

    toolRegistry.register<Args, String>(name = "payment_status") { args ->
        val status = statusFor(args.transactionId)
        if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment status for transaction ${args.transactionId}"
        }
    }

    return AIAgent(
        promptExecutor = executor,
        model = OpenAIModels.Chat.GPT4oMini as LLModel,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
