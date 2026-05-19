package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

public class PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    public fun paymentStatus(transactionId: String): String =
        paymentStatuses[transactionId.trim().uppercase()] ?: "Cannot find"
}

public fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer questions about payment status.

            Extract the transaction ID from the user's request, call the payment_status tool
            with that transactionId, and answer in natural language using the tool result.

            If the tool returns "Cannot find", include that exact phrase in the response.
            Do not invent a status.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 5,
    ) {
        installExtraFeatures()
    }
}
