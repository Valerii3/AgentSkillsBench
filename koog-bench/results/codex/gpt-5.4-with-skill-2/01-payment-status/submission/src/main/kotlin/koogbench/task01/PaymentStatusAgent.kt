package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You answer payment status questions.

Rules:
- Identify the transaction ID in the user's message.
- Always use the payment_status tool to look up the status.
- Never invent a payment status.
- If the tool returns "Cannot find", reply with a natural language sentence that includes "Cannot find".
- If the tool returns a known status, reply with a natural language sentence that includes that status exactly.
"""

private class PaymentStatusTools : ToolSet {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool(customName = "payment_status")
    @LLMDescription("Look up the status of a payment by transaction ID.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, such as T1001.") transactionId: String,
    ): String = statuses[transactionId.trim().uppercase()] ?: "Cannot find"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tools(PaymentStatusTools())
        },
        systemPrompt = SYSTEM_PROMPT.trim(),
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
