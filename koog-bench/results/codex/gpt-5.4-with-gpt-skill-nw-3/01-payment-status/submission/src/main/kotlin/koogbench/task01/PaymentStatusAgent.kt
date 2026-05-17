package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequestForceOneTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.reflect.typeOf

private val payments = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private const val SYSTEM_PROMPT = """
You answer payment status questions.
Always use the payment_status tool to look up the transaction status.
Extract the transaction ID from the user's request and pass it as the transactionId argument.
If the tool returns a known status, answer in natural language and include that exact status.
If the tool indicates the transaction is missing, your answer must include the exact text "Cannot find".
Do not invent statuses or transaction IDs.
"""

@Tool(customName = "payment_status")
@LLMDescription("Looks up the payment status for a transaction ID such as T1001.")
fun lookupPaymentStatus(
    @LLMDescription("The transaction ID to look up, for example T1001.")
    transactionId: String,
): String {
    val normalizedTransactionId = transactionId.trim().uppercase()
    val status = payments[normalizedTransactionId]
    return if (status == null) {
        "Cannot find transaction $normalizedTransactionId"
    } else {
        "Transaction $normalizedTransactionId has status $status"
    }
}

@OptIn(ExperimentalStdlibApi::class)
fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(::lookupPaymentStatus)
    }
    val paymentStatusTool = toolRegistry.getTool("payment_status")

    val paymentStatusStrategy = strategy<String, String>("payment-status-lookup") {
        val requestLookup by nodeLLMRequestForceOneTool(tool = paymentStatusTool)
        val executeLookup by nodeExecuteTool()
        val answerUser by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestLookup)
        edge(requestLookup forwardTo nodeFinish onAssistantMessage { true })
        edge(requestLookup forwardTo executeLookup onToolCall(paymentStatusTool))
        edge(executeLookup forwardTo answerUser)
        edge(answerUser forwardTo nodeFinish onAssistantMessage { true })
        edge(answerUser forwardTo executeLookup onToolCall(paymentStatusTool))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task01-payment-status") {
            system(SYSTEM_PROMPT.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return GraphAIAgent(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = paymentStatusStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
