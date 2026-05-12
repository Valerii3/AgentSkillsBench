package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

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
): AIAgent<String, String> =
    GraphAIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("payment-status-agent") {
                system(
                    """
                    You answer questions about payment status.
                    Identify the transaction ID mentioned by the user.
                    Always use the payment_status tool to look up the status.
                    If the tool returns Cannot find, respond with Cannot find.
                    Otherwise, reply in natural language and include the status.
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
        ),
    ) {
        tool("payment_status") { transactionId: String ->
            paymentStatuses[transactionId] ?: "Cannot find"
        }

        installExtraFeatures()
    }
