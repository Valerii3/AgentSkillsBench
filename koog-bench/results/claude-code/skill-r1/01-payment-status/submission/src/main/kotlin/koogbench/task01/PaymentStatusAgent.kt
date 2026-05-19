package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Payment status lookup tools")
class PaymentTools : ToolSet {
    private val paymentData = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending"
    )

    @Tool
    @LLMDescription("Look up the payment status for a transaction")
    fun payment_status(
        @LLMDescription("The transaction ID to look up") transactionId: String
    ): String {
        val status = paymentData[transactionId]
        return if (status != null) {
            status
        } else {
            "Cannot find"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = executor.model,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a payment status lookup assistant. When a user asks about a transaction status:
            1. Extract the transaction ID from their query
            2. Use the payment_status tool to look up the status
            3. Return a natural language response with the status information
        """.trimIndent(),
        maxIterations = 10,
        installFeatures = installExtraFeatures
    )
}
