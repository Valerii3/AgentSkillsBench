package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

private const val SYSTEM_PROMPT = """
You answer questions about payment status.
Always use the payment_status tool to look up a transaction before answering.
Extract the transaction ID from the user's message and pass it as transactionId.
If the tool reports an unknown transaction, reply with a natural language answer that includes "Cannot find".
Keep answers short and include the payment status when found.
"""

private class PaymentStatusTools : ToolSet {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Tool
    fun `payment_status`(transactionId: String): String {
        val normalizedId = transactionId.trim().uppercase()
        val status = statuses[normalizedId]
        return if (status == null) {
            "Cannot find payment status for transaction $normalizedId"
        } else {
            "Payment status for transaction $normalizedId is $status"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = SYSTEM_PROMPT.trimIndent(),
            maxIterations = 4,
        ),
        toolRegistry = ToolRegistry {
            tools(PaymentStatusTools())
        },
        installFeatures = {
            installExtraFeatures()
        },
    )
