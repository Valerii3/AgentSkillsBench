package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = transfers.toList()
}

private data class Recipient(val id: Int, val name: String, val surname: String, val phone: String)

@LLMDescription("Tools for checking balances and sending money to known recipients")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private val validRecipients = mapOf(
        100 to Recipient(
            id = 100,
            name = "Alice",
            surname = "Smith",
            phone = "+1 415 555 1234",
        ),
    )

    @Tool(customName = "getBalance")
    @LLMDescription("Return the current balance for a user account.")
    fun getBalance(
        @LLMDescription("The user account identifier")
        userId: Int,
    ): String = "Balance for user $userId is 200."

    @Tool(customName = "sendMoney")
    @LLMDescription("Send money from one user to a known recipient and record the transfer.")
    fun sendMoney(
        @LLMDescription("The sender's user identifier")
        senderId: Int,
        @LLMDescription("The amount to send")
        amount: Int,
        @LLMDescription("The recipient identifier")
        recipientId: Int,
        @LLMDescription("A short purpose for the transfer")
        purpose: String,
    ): String {
        val recipient = validRecipients[recipientId] ?: return "Invalid recipient"

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )

        return "Sent $amount to ${recipient.name} ${recipient.surname}."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val bankingTools = BankingTools(transferLog)
    val toolRegistry = ToolRegistry {
        bankingTools.asTools().forEach { tool(it) }
    }

    val model = LLModel(
        provider = LLMProvider.OpenAI,
        id = "task06-banking-agent",
        capabilities = listOf(LLMCapability.Tools, LLMCapability.Temperature),
        contextLength = 8_192,
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a concise banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            The only valid recipient is Alice Smith with recipient id 100.
            Never ask for confirmation or interactively wait for input.
            Keep responses short and natural.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
