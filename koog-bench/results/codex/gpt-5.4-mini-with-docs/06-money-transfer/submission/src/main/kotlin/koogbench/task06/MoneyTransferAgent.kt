package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val entries = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        entries += t
    }

    fun all(): List<SentTransfer> = entries.toList()
}

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val recipientsById = listOf(
    Recipient(100, "Alice", "Smith", "+1 415 555 1234"),
).associateBy { it.id }

@LLMDescription("Banking tools for checking balance and sending money.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("Returns the current balance for the given user.")
    fun getBalance(
        @LLMDescription("The unique identifier of the user whose balance should be returned.") userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool
    @LLMDescription("Sends money to a known recipient and records successful transfers.")
    fun sendMoney(
        @LLMDescription("Sender user id.") senderId: Int,
        @LLMDescription("Amount to transfer.") amount: Int,
        @LLMDescription("Recipient id.") recipientId: Int,
        @LLMDescription("Transfer purpose.") purpose: String,
    ): String {
        val recipient = recipientsById[recipientId] ?: return "Invalid recipient"
        val transfer = SentTransfer(senderId, amount, recipientId, purpose)
        transferLog.record(transfer)
        return "Sent $amount to ${recipient.name} ${recipient.surname}."
    }
}

private const val BANKING_SYSTEM_PROMPT = """
    You are a concise banking assistant.
    Use getBalance for balance questions and sendMoney for transfer requests.
    The user's id is 123.
    The only valid recipient is Alice Smith with recipient id 100.
    If the recipient is unknown, the transfer must fail.
    Return a short natural-language response after using the tools.
""".trimIndent()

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
        systemPrompt = BANKING_SYSTEM_PROMPT,
        temperature = 0.0,
        maxIterations = 8,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
