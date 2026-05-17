package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

private const val SYSTEM_PROMPT = """
You answer payment-status questions.
Extract the transaction ID from the user's request and call the `payment_status` tool.
Use the tool result in your final reply.
If the tool returns `Cannot find`, clearly tell the user that the transaction cannot be found.
"""

private val PAYMENT_STATUSES = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

@LLMDescription("Tools for looking up payment status by transaction ID.")
class PaymentStatusTools : ToolSet {
    @Tool
    @LLMDescription("Looks up the payment status for a transaction ID.")
    fun payment_status(
        @LLMDescription("The transaction ID to look up.")
        transactionId: String,
    ): String = PAYMENT_STATUSES[transactionId.trim().uppercase()] ?: "Cannot find"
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
        toolRegistry = toolRegistry,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = SYSTEM_PROMPT.trimIndent(),
            maxIterations = 6,
        ),
    ) {
        installExtraFeatures()
    }
}
