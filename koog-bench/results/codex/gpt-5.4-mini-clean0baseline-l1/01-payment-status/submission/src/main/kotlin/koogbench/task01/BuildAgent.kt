package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("payment-status-agent") {
            system(
                """
                You answer questions about payment status.

                Use the payment_status tool whenever the user asks about a transaction.
                The tool returns either the status for a known transaction ID or "Cannot find".
                Reply in natural language and include the returned status in your answer.
                """.trimIndent(),
            )
        },
        model = mockk<LLModel>(relaxed = true),
    )

    return GraphAIAgent(executor, config) {
        installExtraFeatures()

        tool(
            name = "payment_status",
            description = "Look up the payment status for a transaction ID.",
        ) { transactionId: String ->
            paymentStatuses[transactionId] ?: "Cannot find"
        }
    }
}
