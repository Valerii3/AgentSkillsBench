package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private class PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "Look up the payment status for a transaction ID.",
) {
    @Serializable
    data class Args(
        val transactionId: String,
    )

    override suspend fun execute(args: Args): String {
        val status = statuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment status for transactionId=${args.transactionId}"
        }
    }

    private companion object {
        val statuses = mapOf(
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
        tool(PaymentStatusTool())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "Answer payment status questions by using the payment_status tool.",
    ) {
        installExtraFeatures()
    }
}
