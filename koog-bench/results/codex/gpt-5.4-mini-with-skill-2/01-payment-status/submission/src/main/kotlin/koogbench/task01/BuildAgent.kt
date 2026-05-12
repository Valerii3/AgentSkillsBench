package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@Serializable
private data class PaymentStatusArgs(
    val transactionId: String,
)

private class PaymentStatusTool : SimpleTool<PaymentStatusArgs>(
    argsSerializer = PaymentStatusArgs.serializer(),
    name = "payment_status",
    description = "Look up the payment status for a transaction ID.",
) {
    override suspend fun execute(args: PaymentStatusArgs): String {
        val normalizedId = Regex("T\\d{4}", RegexOption.IGNORE_CASE)
            .find(args.transactionId.trim())
            ?.value
            ?.uppercase()
            ?: return "Cannot find"

        return paymentStatuses[normalizedId] ?: "Cannot find"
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
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a payment status assistant.
            For every user request, extract the transaction ID and call the payment_status tool with that exact ID.
            Never answer from memory.
            After the tool returns, answer in one short natural language sentence that includes the status.
            If the tool returns Cannot find, reply with Cannot find.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
