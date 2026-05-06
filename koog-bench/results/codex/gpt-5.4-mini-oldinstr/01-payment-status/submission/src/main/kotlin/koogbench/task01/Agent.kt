package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.AIAgentStrategies.reActStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
data class Args(val transactionId: String)

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private object PaymentStatusTool : SimpleTool<Args>(
    Args.serializer(),
    "payment_status",
    "Looks up the current payment status for a transaction ID.",
) {
    override suspend fun execute(args: Args): String {
        val status = paymentStatuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment status for transactionId=${args.transactionId}"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry(listOf(PaymentStatusTool))

    val config = AIAgentConfig(
        prompt = prompt("payment-status-agent") {
            system(
                "You help users check payment status. " +
                    "Always call the payment_status tool with the transaction ID, then answer using the tool result."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent.builder()
        .promptExecutor(executor)
        .agentConfig(config)
        .toolRegistry(toolRegistry)
        .graphStrategy(reActStrategy())
        .install { featureContext ->
            featureContext.installExtraFeatures()
        }
        .build()
}
