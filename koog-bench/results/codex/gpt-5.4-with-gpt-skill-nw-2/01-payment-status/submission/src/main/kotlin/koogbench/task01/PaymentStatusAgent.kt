package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@Tool
@LLMDescription("Looks up the payment status for a transaction ID.")
fun payment_status(
    @LLMDescription("The transaction ID to look up, for example T1001.")
    transactionId: String,
): String {
    val normalizedTransactionId = transactionId.trim().uppercase()
    val status = paymentStatuses[normalizedTransactionId]

    return if (status == null) {
        "Cannot find transaction $normalizedTransactionId."
    } else {
        "Transaction $normalizedTransactionId has payment status $status."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer questions about payment status.
            Always use the payment_status tool to look up the transaction mentioned by the user.
            The tool accepts exactly one argument named transactionId.
            Transaction IDs look like T1001.
            Do not guess or invent a status.
            If the tool says Cannot find, your reply must include the exact phrase "Cannot find".
            Otherwise, reply with one short natural-language sentence that includes the payment status from the tool result.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tool(::payment_status)
        },
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
