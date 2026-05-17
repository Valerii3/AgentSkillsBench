package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private val transactionIdRegex = Regex("""\bT\d+\b""", RegexOption.IGNORE_CASE)

@Serializable
data class Args(val transactionId: String)

private class PaymentStatusTool : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "payment_status",
    description = "Looks up the current payment status for a transaction ID.",
) {
    override suspend fun execute(args: Args): String {
        val normalizedId = args.transactionId.trim().uppercase()
        val status = paymentStatuses[normalizedId]

        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find transaction with ID: $normalizedId"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val paymentStatusTool = PaymentStatusTool()
    val toolRegistry = ToolRegistry {
        tool(paymentStatusTool)
    }
    val graphStrategy = strategy<String, String>("payment-status-lookup") {
        val lookupPaymentStatus by node<String, String> { input ->
            val transactionId = transactionIdRegex.find(input)?.value?.uppercase() ?: input.trim()

            llm.writeSession {
                findTool(paymentStatusTool).execute(Args(transactionId), config.serializer).content
            }
        }

        edge(nodeStart forwardTo lookupPaymentStatus)
        edge(lookupPaymentStatus forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig.withSystemPrompt(
            prompt = "Use the registered payment_status tool to answer payment status questions.",
            llm = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 3,
        ),
        strategy = graphStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
