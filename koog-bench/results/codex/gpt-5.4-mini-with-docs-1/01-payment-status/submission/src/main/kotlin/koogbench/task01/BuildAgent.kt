package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

private object PaymentStatusTools : ToolSet {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool(customName = "payment_status")
    @LLMDescription("Look up the payment status for a transaction ID. Returns Cannot find if the transaction is unknown.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up")
        transactionId: String,
    ): String = statuses[transactionId.trim().uppercase()] ?: "Cannot find"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools)
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You answer questions about payment status.
            Extract the transaction ID from the user request.
            Use the payment_status tool to look it up.
            If the tool returns Cannot find, reply with exactly Cannot find.
            Otherwise, respond in natural language and include the status.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        strategy = chatAgentStrategy(),
    ) {
        installExtraFeatures()
    }
}
