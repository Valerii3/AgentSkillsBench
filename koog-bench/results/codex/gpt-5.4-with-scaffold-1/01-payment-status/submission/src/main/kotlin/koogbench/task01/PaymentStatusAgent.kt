package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.session.callTool
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import kotlinx.serialization.Serializable

private val transactionIdPattern = Regex("""\bT\d+\b""", RegexOption.IGNORE_CASE)

private val paymentStatuses = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private data class ResolvedRequest(
    val originalRequest: String,
    val transactionId: String?,
)

private data class PaymentLookupResult(
    val transactionId: String?,
    val lookupResult: String,
)

private class PaymentStatusTool : SimpleTool<PaymentStatusTool.Args>(
    argsSerializer = Args.serializer(),
    name = "payment_status",
    description = "Looks up the payment status for a transaction ID."
) {
    @Serializable
    data class Args(
        @property:LLMDescription("The transaction ID to look up.")
        val transactionId: String,
    )

    override suspend fun execute(args: Args): String {
        val normalizedId = args.transactionId.uppercase()
        return paymentStatuses[normalizedId] ?: "Cannot find"
    }
}

private val paymentStatusTool = PaymentStatusTool()

private val agentStrategy = strategy<String, String>("payment-status-lookup") {
    val nodeResolveTransactionId by node<String, ResolvedRequest>("resolveTransactionId") { userRequest ->
        val extractedByModel = llm.writeSession {
            appendPrompt {
                user(userRequest)
            }

            when (val response = requestLLMWithoutTools()) {
                is Message.Assistant -> extractTransactionId(response.content)
                else -> null
            }
        }

        ResolvedRequest(
            originalRequest = userRequest,
            transactionId = extractedByModel ?: extractTransactionId(userRequest),
        )
    }

    val nodeLookupStatus by node<ResolvedRequest, PaymentLookupResult>("lookupStatus") { request ->
        val transactionId = request.transactionId?.uppercase()
        val lookupResult = llm.writeSession {
            callTool(
                paymentStatusTool,
                PaymentStatusTool.Args(transactionId = transactionId.orEmpty()),
            ).content
        }

        PaymentLookupResult(
            transactionId = transactionId,
            lookupResult = lookupResult,
        )
    }

    val nodeComposeResponse by node<PaymentLookupResult, String>("composeResponse") { result ->
        val transactionId = result.transactionId ?: "the provided transaction"
        if (result.lookupResult == "Cannot find") {
            "Cannot find payment status for transaction $transactionId."
        } else {
            "The payment status for transaction $transactionId is ${result.lookupResult}."
        }
    }

    edge(nodeStart forwardTo nodeResolveTransactionId)
    edge(nodeResolveTransactionId forwardTo nodeLookupStatus)
    edge(nodeLookupStatus forwardTo nodeComposeResponse)
    edge(nodeComposeResponse forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(paymentStatusTool)
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You extract transaction IDs from user requests.
            Reply with only the transaction ID, such as T1001.
            If no transaction ID is present, reply with UNKNOWN.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4o,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun extractTransactionId(text: String): String? {
    return transactionIdPattern.find(text)?.value?.uppercase()
}
