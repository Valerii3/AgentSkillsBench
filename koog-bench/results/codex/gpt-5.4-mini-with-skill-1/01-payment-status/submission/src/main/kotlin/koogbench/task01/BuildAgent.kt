package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@LLMDescription("Tools for looking up payment status by transaction ID")
class PaymentStatusTools : ToolSet {
    @Tool
    @LLMDescription("Look up the payment status for the given transaction ID")
    fun payment_status(
        @LLMDescription("Transaction ID to look up") transactionId: String,
    ): String {
        val status = paymentStatuses[transactionId.trim()]
        return if (status != null) {
            "The payment status for $transactionId is $status."
        } else {
            "Cannot find"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tools(PaymentStatusTools())
        },
        systemPrompt = """
            You are a payment support assistant.
            Always use the payment_status tool to look up the transaction ID mentioned by the user.
            Reply naturally using the tool result.
            If the transaction ID cannot be found, say Cannot find.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
