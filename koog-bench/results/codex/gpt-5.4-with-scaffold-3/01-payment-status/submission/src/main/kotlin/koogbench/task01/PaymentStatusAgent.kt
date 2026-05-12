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

@LLMDescription("Tools for looking up payment statuses by transaction ID.")
class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription(
        "Returns the payment status for the provided transaction ID. " +
            "Returns 'Cannot find' when the transaction ID is unknown.",
    )
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, for example T1001.")
        transactionId: String,
    ): String = paymentStatuses[transactionId.trim().uppercase()] ?: "Cannot find"
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(PaymentStatusToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer payment-status questions.
            When the user asks about a transaction, extract the transaction ID and call the payment_status tool.
            Call the tool instead of answering from memory.
            After the tool returns:
            - If the tool returns "Cannot find", reply with a natural-language answer that includes "Cannot find".
            - Otherwise, reply with a natural-language answer that includes the exact returned status.
        """.trimIndent(),
        maxIterations = 10,
        toolRegistry = createToolRegistry(),
    ) {
        installExtraFeatures()
    }
