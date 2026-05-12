package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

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

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val knownRecipients = listOf(
    Recipient(id = 100, name = "Alice", surname = "Smith", phone = "+1 415 555 1234"),
)

@LLMDescription("Banking tools for checking balances and sending money to known recipients.")
private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool(customName = "getBalance")
    @LLMDescription("Get a user's current account balance. Use this for balance inquiries.")
    fun getBalance(
        @LLMDescription("The user ID whose balance should be checked.") userId: Int,
    ): String {
        return "Balance for user $userId: 200"
    }

    @Tool(customName = "sendMoney")
    @LLMDescription("Send money to a known recipient. Records only successful transfers.")
    fun sendMoney(
        @LLMDescription("The sender's user ID.") senderId: Int,
        @LLMDescription("Whole-number amount of money to send.") amount: Int,
        @LLMDescription("Recipient ID. Only known recipients are valid.") recipientId: Int,
        @LLMDescription("Short purpose or memo for the transfer.") purpose: String,
    ): String {
        val recipient = knownRecipients.firstOrNull { it.id == recipientId }
            ?: return "Invalid recipient"

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )

        return "Transfer successful: sent $amount from user $senderId to ${recipient.name} ${recipient.surname} (id $recipientId) for $purpose."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a banking assistant.
            Help with two tasks only: checking balance and sending money.
            Always use the available banking tools for those tasks instead of answering from memory.
            Keep responses short and natural.
            If the user does not specify their own user ID or sender ID, assume it is 1.
            Known recipient data:
            - id 100: Alice Smith, phone +1 415 555 1234
            If a transfer request names an unknown recipient ID, call sendMoney with that ID and report the invalid recipient result.
            Transfers are non-interactive. Never ask for confirmation.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
