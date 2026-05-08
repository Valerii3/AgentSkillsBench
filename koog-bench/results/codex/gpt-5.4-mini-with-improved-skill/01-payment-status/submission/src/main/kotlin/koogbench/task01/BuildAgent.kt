package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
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

private const val SYSTEM_PROMPT = """
    You are a payment status lookup assistant.
    When the user asks about a transaction, extract the transaction ID, call the
    payment_status tool with that ID, and then answer in natural language using
    the tool result.
    If the transaction is unknown, reply with the exact phrase Cannot find.
    Keep the answer short and direct.
""".trimIndent()

@LLMDescription("Tools for looking up static payment statuses by transaction ID.")
class PaymentStatusTools : ToolSet {
    @Tool(customName = "payment_status")
    @LLMDescription(
        "Look up the payment status for a transaction ID. Returns the matching " +
            "status or Cannot find if the transaction is unknown."
    )
    fun paymentStatus(
        @LLMDescription("The transaction ID to look up, such as T1001.")
        transactionId: String,
    ): String {
        val normalizedTransactionId = transactionId.trim().uppercase()
        return paymentStatuses[normalizedTransactionId] ?: "Cannot find"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(PaymentStatusTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("payment-status") {
            system(SYSTEM_PROMPT)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 5,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
