package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

@LLMDescription("Tools for looking up payment status by transaction ID.")
class PaymentStatusTools : ToolSet {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool(customName = "payment_status")
    @LLMDescription("Look up the payment status for a transaction ID. Returns the status or the exact text Cannot find if the transaction is unknown.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, such as T1001.")
        transactionId: String,
    ): String {
        val normalizedId = transactionId.trim().uppercase()
        return statuses[normalizedId] ?: "Cannot find"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a payment status assistant.
            Identify the transaction ID from the user's request.
            Always look up the status by calling the payment_status tool.
            Reply with a short natural language answer that includes the returned status.
            If the tool returns Cannot find, include Cannot find in your reply.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 3,
        installFeatures = {
            @Suppress("UNCHECKED_CAST")
            (this as GraphAIAgent.FeatureContext).installExtraFeatures()
        },
    )
}
