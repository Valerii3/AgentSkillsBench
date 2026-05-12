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

@LLMDescription("Payment status lookup tool")
class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Look up the status for a payment transaction by its transaction ID.")
    fun paymentStatus(
        @LLMDescription("Transaction identifier, such as T1001")
        transactionId: String,
    ): String = paymentStatuses[transactionId] ?: "Cannot find"
}

private fun paymentStatusToolRegistry(): ToolRegistry = ToolRegistry {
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
            You answer questions about payment status.
            When the user mentions a transaction ID, call the payment_status tool with that ID.
            Reply with a short natural-language sentence that includes the returned status.
            If the tool returns Cannot find, reply exactly with Cannot find.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
        toolRegistry = paymentStatusToolRegistry(),
    ) {
        installExtraFeatures()
    }
