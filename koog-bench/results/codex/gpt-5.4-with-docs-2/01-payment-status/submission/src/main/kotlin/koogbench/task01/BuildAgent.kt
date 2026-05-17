package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private const val SYSTEM_PROMPT = """
You answer questions about payment status.
Always use the payment_status tool to look up the status for the transaction ID mentioned by the user.
Extract the transaction ID from the user's request and pass it as the transactionId argument.
After the tool returns, reply with exactly the tool result and nothing else.
If no transaction ID is present, reply with: Cannot find transaction ID in the request.
"""

@Tool(customName = "payment_status")
@LLMDescription("Looks up the payment status for a transaction ID.")
fun paymentStatus(
    @LLMDescription("The transaction ID to look up.")
    transactionId: String,
): String {
    val normalizedId = transactionId.trim().uppercase()
    val status = paymentStatuses[normalizedId]

    return if (status != null) {
        "Transaction $normalizedId status: $status."
    } else {
        "Cannot find transaction $normalizedId."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4o,
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(::paymentStatus)
        },
    ) {
        installExtraFeatures()
    }
