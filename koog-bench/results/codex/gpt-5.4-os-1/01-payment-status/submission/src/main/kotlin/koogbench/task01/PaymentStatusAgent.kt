package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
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

@LLMDescription("Tools for looking up payment status by transaction ID.")
public class PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription(
        "Look up the payment status for a transaction ID. " +
            "Returns a message that starts with 'Cannot find' when the ID is unknown."
    )
    public fun paymentStatus(
        @LLMDescription("Transaction ID, for example T1001.")
        transactionId: String,
    ): String {
        val normalizedTransactionId = transactionId.trim().uppercase()
        val status = PAYMENT_STATUSES[normalizedTransactionId]

        return if (status != null) {
            "Payment status for $normalizedTransactionId: $status"
        } else {
            "Cannot find payment status for $normalizedTransactionId"
        }
    }
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer questions about payment status.
            Extract the transaction ID from the user's request.
            Always call the tool named payment_status exactly once with the transactionId argument.
            Normalize transaction IDs to uppercase before calling the tool.
            After the tool responds, answer in natural language and include the tool result.
            If the tool says it cannot find the transaction, state that clearly.
            If the user message does not contain a transaction ID, say that you cannot identify one.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
