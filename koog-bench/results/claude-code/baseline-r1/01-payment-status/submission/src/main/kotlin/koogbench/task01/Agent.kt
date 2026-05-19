package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = GraphAIAgent.builder<String, String>(executor)
        .systemPrompt("""
            You are a helpful payment status lookup assistant.
            When a user asks about a payment, identify the transaction ID they mention
            and use the payment_status tool to look it up. Respond with the payment status
            in natural language.
        """.trimIndent())
        .addTool(PaymentStatusTool())
        .build()

    // Install extra features for benchmarking and tracing
    agent.features().installExtraFeatures()

    return agent
}

class PaymentStatusTool {
    val name = "payment_status"
    val description = "Look up the payment status for a transaction"

    private val database = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending"
    )

    fun execute(transactionId: String): String {
        return database[transactionId] ?: "Cannot find"
    }
}
