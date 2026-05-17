package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.AIAgentGraphStrategy
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

@Serializable
@LLMDescription("Arguments for looking up a payment transaction by ID.")
data class Args(
    @property:LLMDescription("Transaction identifier such as T1001.")
    val transactionId: String,
)

private class PaymentStatusTool : SimpleTool<Args>(
    argsType = typeToken<Args>(),
    name = "payment_status",
    description = "Looks up a payment transaction and returns its current status.",
) {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    override suspend fun execute(args: Args): String {
        val status = statuses[args.transactionId]
        return if (status != null) {
            "Current state of the payment is: $status"
        } else {
            "Cannot find payment with transaction ID ${args.transactionId}"
        }
    }
}

private val transactionIdRegex = Regex("""\bT[0-9A-Za-z]+\b""")

private fun extractTransactionId(input: String): String =
    transactionIdRegex.find(input)?.value ?: input.trim()

private fun paymentStatusStrategy(): AIAgentGraphStrategy<String, String> = strategy("payment_status_lookup") {
    val lookupPaymentStatus by node<String, String>("lookup_payment_status") { input ->
        val transactionId = extractTransactionId(input)

        llm.writeSession {
            val paymentStatusTool = findTool(PaymentStatusTool::class)
            paymentStatusTool.execute(Args(transactionId), config.serializer).content
        }
    }

    edge(nodeStart forwardTo lookupPaymentStatus)
    edge(lookupPaymentStatus forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(PaymentStatusTool())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = paymentStatusStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "Use the payment_status tool to answer payment status questions.",
        maxIterations = 3,
    ) {
        installExtraFeatures()
    }
}
