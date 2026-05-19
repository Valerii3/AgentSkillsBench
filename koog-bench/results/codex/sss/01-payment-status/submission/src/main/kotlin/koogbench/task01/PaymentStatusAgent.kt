package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@LLMDescription("Tools for looking up payment transaction statuses")
private class PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription("Look up the payment status for a transaction ID")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up")
        transactionId: String,
    ): String {
        val normalizedId = extractTransactionId(transactionId)
        val status = normalizedId?.let(paymentStatuses::get)

        return if (status != null) {
            "Transaction $normalizedId has status $status."
        } else {
            "Cannot find payment status for transaction ${normalizedId ?: transactionId.trim()}."
        }
    }

    private fun extractTransactionId(raw: String): String? =
        TRANSACTION_ID_REGEX.find(raw.uppercase())?.value

    private companion object {
        val TRANSACTION_ID_REGEX = Regex("""T\d+""")
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = tools,
        systemPrompt = """
            You answer questions about payment transaction status.
            
            Rules:
            - Find the transaction ID mentioned by the user.
            - Always use the payment_status tool to perform the lookup.
            - Do not invent statuses.
            - If the tool says it cannot find the transaction, respond with a concise natural-language answer that includes "Cannot find".
            - If the tool returns a status, respond with a concise natural-language answer that includes that status.
            - Only answer payment-status questions.
        """.trimIndent(),
    ) {
        installExtraFeatures()
    }
}
