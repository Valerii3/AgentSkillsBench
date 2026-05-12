package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.entity.AIAgentGraphStrategyBuilder
import ai.koog.agents.core.agent.entity.ToolSelectionStrategy
import ai.koog.agents.core.agent.entity.forwardTo
import ai.koog.agents.core.dsl.extension.nodeExecuteSingleTool
import ai.koog.agents.core.environment.SafeTool
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.type.typeToken
import kotlinx.serialization.Serializable
import koogbench.benchAgentConfig
import kotlin.reflect.typeOf

private val transactionIdPattern = Regex("""(?i)\bT\d{4}\b""")

private object PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsType = typeToken<Args>(),
    name = NAME,
    description = "Looks up the payment status for a transaction ID.",
) {
    const val NAME = "payment_status"

    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Serializable
    data class Args(val transactionId: String)

    override suspend fun execute(args: Args): String {
        val normalizedId = args.transactionId.trim().uppercase()
        val status = statuses[normalizedId]
        return if (status != null) {
            "The payment status for transaction $normalizedId is $status."
        } else {
            "Cannot find transaction $normalizedId."
        }
    }
}

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = AIAgentGraphStrategyBuilder<String, String>(
        name = "payment-status-lookup",
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        toolSelectionStrategy = ToolSelectionStrategy.ALL,
    ).apply {
        val extractTransactionId by node<String, PaymentStatusTool.Args>("extractTransactionId") { input ->
            val transactionId = transactionIdPattern.find(input)?.value?.uppercase().orEmpty()
            PaymentStatusTool.Args(transactionId = transactionId)
        }
        val lookupPaymentStatus by nodeExecuteSingleTool(
            name = "lookupPaymentStatus",
            tool = PaymentStatusTool,
        )
        val formatResponse by node<SafeTool.Result<String>, String>("formatResponse") { result ->
            result.content
        }

        edge(nodeStart forwardTo extractTransactionId)
        edge(extractTransactionId forwardTo lookupPaymentStatus)
        edge(lookupPaymentStatus forwardTo formatResponse)
        edge(formatResponse forwardTo nodeFinish)
    }.build()

    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTool)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfig(
            systemPrompt = "You answer payment status questions by using the payment_status tool.",
            maxIterations = 4,
        ),
        strategy = strategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
