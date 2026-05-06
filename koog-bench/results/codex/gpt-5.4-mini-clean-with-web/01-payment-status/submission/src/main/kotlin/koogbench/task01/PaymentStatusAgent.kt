package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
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

@LLMDescription("Tools for looking up payment status by transaction identifier.")
class PaymentStatusToolSet : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription("Looks up the payment status for a transaction ID and returns the status or Cannot find.")
    fun paymentStatus(
        @LLMDescription("The transaction identifier to look up.")
        transactionId: String,
    ): String = paymentStatuses[transactionId] ?: "Cannot find"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusToolSet())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer questions about payment status.
            Extract the transaction ID from the user's message.
            Always call the payment_status tool with the transactionId argument before answering.
            Reply in natural language and include the returned status.
            If the tool returns Cannot find, reply with Cannot find.
        """.trimIndent(),
        maxIterations = 5,
        installFeatures = installExtraFeatures,
    )
}
