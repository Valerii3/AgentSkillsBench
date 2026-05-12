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

private const val SYSTEM_PROMPT = """
You are a payment status lookup assistant.
When the user asks about a transaction, identify the transaction ID and call the payment_status tool.
Answer in natural language and include the returned status.
If the tool returns "Cannot find", respond with that exact phrase in your answer.
"""

private class PaymentStatusToolSet : ToolSet {
    @Tool("payment_status")
    @LLMDescription("Look up the payment status for a transaction ID.")
    fun paymentStatus(
        @LLMDescription("The transaction identifier to look up.")
        transactionId: String,
    ): String = when (transactionId.uppercase()) {
        "T1001" -> "Paid"
        "T1002" -> "Unpaid"
        "T1003" -> "Paid"
        "T1004" -> "Paid"
        "T1005" -> "Pending"
        else -> "Cannot find"
    }
}

private fun createToolRegistry(): ToolRegistry =
    ToolRegistry {
        tools(PaymentStatusToolSet().asTools())
    }

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        temperature = 0.0,
        maxIterations = 5,
        toolRegistry = createToolRegistry(),
    ) {
        installExtraFeatures()
    }
