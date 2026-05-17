package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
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
data class Args(val transactionId: String)

private class PaymentStatusTool : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "payment_status",
    description = "Looks up a payment by transaction ID and returns its current status.",
) {
    override suspend fun execute(args: Args): String {
        val status = paymentStatuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment with transaction ID ${args.transactionId}"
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

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = """
            You answer questions about payment status.
            Always use the payment_status tool before answering any payment lookup request.
            Extract the transaction ID exactly and pass it as transactionId.
            After the tool returns, answer with the tool result.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
