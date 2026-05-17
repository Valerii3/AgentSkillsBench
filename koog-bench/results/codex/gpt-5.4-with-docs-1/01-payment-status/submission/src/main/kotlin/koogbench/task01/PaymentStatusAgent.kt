package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val SYSTEM_PROMPT = """
You answer payment-status questions.
Always find the transaction ID mentioned by the user and call the payment_status tool with that exact ID.
Do not guess or fabricate a status.
If the tool reports that the transaction cannot be found, reply with a natural sentence that includes the words "Cannot find".
If the tool returns a known status, reply with a natural sentence that includes the status and the transaction ID.
Keep the answer concise.
"""

private val paymentAgentStrategy = strategy<String, String>("payment-status-lookup") {
    val request by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onAssistantMessage { true })
    edge(request forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
}

@LLMDescription("Looks up the payment status for a transaction ID from the built-in payment dataset.")
class PaymentStatusTools : ToolSet {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    private fun normalizeTransactionId(transactionId: String): String =
        transactionId.trim().trim(',', '.', '!', '?', ':', ';', '"', '\'').uppercase()

    @Tool(customName = "payment_status")
    @LLMDescription("Returns the payment status for the given transaction ID, or a Cannot find message if the ID is unknown.")
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, such as T1001.")
        transactionId: String,
    ): String {
        val normalizedTransactionId = normalizeTransactionId(transactionId)
        return statuses[normalizedTransactionId]
            ?.let { "Transaction $normalizedTransactionId status: $it" }
            ?: "Cannot find transaction $normalizedTransactionId"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        toolRegistry = toolRegistry,
        strategy = paymentAgentStrategy,
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }
}
