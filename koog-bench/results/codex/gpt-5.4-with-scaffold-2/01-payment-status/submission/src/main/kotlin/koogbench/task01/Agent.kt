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
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatusStrategy = strategy<String, String>("payment-status-strategy") {
    val requestNode by nodeLLMRequest()
    val executeToolNode by nodeExecuteTool()
    val sendToolResultNode by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestNode)
    edge(requestNode forwardTo nodeFinish onAssistantMessage { true })
    edge(requestNode forwardTo executeToolNode onToolCall { true })
    edge(executeToolNode forwardTo sendToolResultNode)
    edge(sendToolResultNode forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResultNode forwardTo executeToolNode onToolCall { true })
}

@LLMDescription(
    "Payment status lookup tools. Always use payment_status to answer questions about transaction status."
)
class PaymentStatusToolSet : ToolSet {
    private val paymentStatuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool("payment_status")
    @LLMDescription(
        "Looks up the payment status for a transaction ID and returns a user-ready answer. " +
            "Use this tool whenever the user asks about a payment or transaction status."
    )
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, for example T1001.")
        transactionId: String,
    ): String {
        val normalizedId = normalizeTransactionId(transactionId)
        val status = paymentStatuses[normalizedId]

        return if (status != null) {
            "Transaction $normalizedId has status: $status."
        } else {
            "Cannot find transaction $normalizedId."
        }
    }

    private fun normalizeTransactionId(transactionId: String): String =
        transactionId
            .trim()
            .trimEnd('.', ',', '?', '!', ';', ':')
            .uppercase()
}

private fun createToolRegistry(): ToolRegistry = ToolRegistry {
    tools(PaymentStatusToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = paymentStatusStrategy,
        toolRegistry = createToolRegistry(),
    ) {
        installExtraFeatures()
    }
