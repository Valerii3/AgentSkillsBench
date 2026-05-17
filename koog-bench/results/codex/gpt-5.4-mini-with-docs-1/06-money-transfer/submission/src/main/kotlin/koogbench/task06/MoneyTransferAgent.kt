package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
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

    fun record(t: SentTransfer) {
        transfers += t
    }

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

class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private val recipientsById = knownRecipients.associateBy { it.id }

    @Tool(customName = "getBalance")
    @LLMDescription("Returns the current account balance for the given user.")
    fun getBalance(
        @LLMDescription("The user identifier whose balance should be returned.") userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool(customName = "sendMoney")
    @LLMDescription("Sends money from one user to a known recipient.")
    fun sendMoney(
        @LLMDescription("Sender user identifier.") senderId: Int,
        @LLMDescription("Amount to send in whole units.") amount: Int,
        @LLMDescription("Recipient identifier.") recipientId: Int,
        @LLMDescription("Short purpose or description of the transfer.") purpose: String,
    ): String {
        val recipient = recipientsById[recipientId]
            ?: return "Invalid recipient"

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )

        return "Sent $amount to ${recipient.name} ${recipient.surname} (${recipient.phone}) for $purpose."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog).asTools())
    }

    return AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking assistant.
            The current user id is 123.
            The only known recipient is Alice Smith with id 100 and phone +1 415 555 1234.
            Use getBalance for balance requests and sendMoney for transfer requests.
            Transfers must be non-interactive: do not ask follow-up questions or request confirmation.
            Keep the response short and natural.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
    ) {
        installExtraFeatures()
    }
}
