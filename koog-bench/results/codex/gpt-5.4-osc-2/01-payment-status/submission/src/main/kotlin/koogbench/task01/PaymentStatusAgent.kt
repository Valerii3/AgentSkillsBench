package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val PAYMENT_STATUSES = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private val TRANSACTION_ID_REGEX = Regex("""T\d+""", RegexOption.IGNORE_CASE)

@LLMDescription("Looks up payment status for a transaction ID.")
public class PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription(
        "Return the payment status for the supplied transaction ID. " +
            "If the ID is unknown, return Cannot find."
    )
    public fun paymentStatus(
        @LLMDescription("Transaction ID such as T1001.")
        transactionId: String,
    ): String {
        val normalizedTransactionId = normalizeTransactionId(transactionId) ?: return "Cannot find"
        return PAYMENT_STATUSES[normalizedTransactionId] ?: "Cannot find"
    }

    private fun normalizeTransactionId(rawTransactionId: String): String? =
        TRANSACTION_ID_REGEX.find(rawTransactionId)?.value?.uppercase()
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer payment status questions.
            Always call the payment_status tool to look up the transaction status.
            Extract the transaction ID from the user's request and pass it as transactionId.
            If the tool returns Cannot find, answer naturally and include the exact phrase Cannot find.
            If the tool returns a status, answer naturally and include that status.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
