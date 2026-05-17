package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private object PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription("Looks up the payment status for a transaction id.")
    fun paymentStatus(
        @LLMDescription("The transaction identifier to look up.")
        transactionId: String,
    ): String = when (transactionId.trim().uppercase()) {
        "T1001" -> "Paid"
        "T1002" -> "Unpaid"
        "T1003" -> "Paid"
        "T1004" -> "Paid"
        "T1005" -> "Pending"
        else -> "Cannot find"
    }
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
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You answer questions about payment status.
            Always use the payment_status tool to look up the transaction id mentioned by the user.
            Return a short natural language answer that includes the status.
            If the tool returns Cannot find, respond exactly with Cannot find.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 3,
    ) {
        installExtraFeatures()
    }
}
