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
    @LLMDescription("Look up the payment status for a transaction ID and return the status text.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up.")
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
        systemPrompt = """
            You answer questions about payment status.
            Extract the transaction ID from the user's request.
            Always call the payment_status tool with that transaction ID before responding.
            Reply in natural language and include the status returned by the tool.
            If the tool returns Cannot find, include Cannot find in your response.
        """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4o,
        temperature = 0.0,
        toolRegistry = toolRegistry,
        maxIterations = 3,
    ) {
        installExtraFeatures()
    }
}
