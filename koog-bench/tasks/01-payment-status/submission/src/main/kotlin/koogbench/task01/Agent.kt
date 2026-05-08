package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("Tools for looking up payment status by transaction ID.")
class PaymentStatusToolSet : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription("Look up the payment status for a transaction ID. Returns the status or Cannot find.")
    fun paymentStatus(
        @LLMDescription("Transaction identifier such as T1001")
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

private val toolRegistry: ToolRegistry = ToolRegistry {
    tools(PaymentStatusToolSet())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You are a payment status assistant.
            Always use the payment_status tool when the user asks about a transaction.
            Identify the transaction ID mentioned in the user's message, call the tool, and answer naturally.
            If the tool returns Cannot find, include Cannot find in the response.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
