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

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@LLMDescription("Looks up payment status for known transaction IDs.")
class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Return the payment status for a transaction ID, or Cannot find when the ID is unknown.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, such as T1001.")
        transactionId: String,
    ): String {
        val normalizedId = Regex("""T\d+""")
            .find(transactionId.uppercase())
            ?.value
            ?: transactionId.trim().uppercase()
        val status = paymentStatuses[normalizedId]
        return if (status != null) {
            "Transaction $normalizedId has payment status: $status."
        } else {
            "Cannot find payment status for transaction $normalizedId."
        }
    }
}

private fun paymentToolRegistry(): ToolRegistry = ToolRegistry {
    tools(PaymentStatusToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt =
            """
            You answer questions about payment status.
            When a user asks about a transaction, extract the transaction ID and call the payment_status tool.
            Base your answer on the tool result.
            If the tool says Cannot find, include Cannot find in your reply.
            Keep the response concise and natural.
            """.trimIndent(),
        temperature = 0.0,
        maxIterations = 10,
        toolRegistry = paymentToolRegistry(),
    ) {
        installExtraFeatures()
    }
