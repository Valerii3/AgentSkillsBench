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

private val transactionIdRegex = Regex("""\bT\d+\b""", RegexOption.IGNORE_CASE)

private val systemPrompt = """
    You answer payment status questions.
    Always use the payment_status tool to look up the answer.
    Extract the transaction ID from the user's request and pass it as the tool argument transactionId.
    If the user includes extra punctuation or wording around the ID, still pass the actual transaction ID.
    After the tool returns, answer in one short natural-language sentence using the tool result.
    If the tool result includes "Cannot find", preserve that exact phrase in your answer.
    Do not invent payment data or answer from memory.
""".trimIndent()

private class PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "Look up the payment status for a transaction ID.",
) {
    @Serializable
    data class Args(val transactionId: String)

    override suspend fun execute(args: Args): String {
        val normalizedTransactionId = normalizeTransactionId(args.transactionId)
            ?: return cannotFind(args.transactionId)

        val status = paymentStatuses[normalizedTransactionId]
            ?: return cannotFind(normalizedTransactionId)

        return "Payment status for transaction $normalizedTransactionId is $status."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val paymentStatusTool = PaymentStatusTool()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tool(paymentStatusTool)
        },
        systemPrompt = systemPrompt,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}

private fun normalizeTransactionId(rawValue: String): String? {
    transactionIdRegex.find(rawValue)?.value?.let { return it.uppercase() }

    val compactValue = rawValue
        .trim()
        .uppercase()
        .replace(Regex("[^A-Z0-9]"), "")

    return compactValue.takeIf { it.matches(Regex("""T\d+""")) }
}

private fun cannotFind(rawValue: String): String {
    val normalized = normalizeTransactionId(rawValue)
    val displayValue = normalized ?: rawValue.trim().ifEmpty { "that transaction" }
    return "Cannot find payment status for transaction $displayValue."
}
