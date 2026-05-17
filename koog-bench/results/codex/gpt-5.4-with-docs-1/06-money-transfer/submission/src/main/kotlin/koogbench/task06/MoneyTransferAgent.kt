package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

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

private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private val recipients = mapOf(
        ALICE.id to ALICE,
    )

    @Tool(customName = "getBalance")
    @LLMDescription("Returns the balance for the known banking user.")
    fun getBalance(
        @LLMDescription("The unique identifier of the banking user.")
        userId: Int,
    ): String = if (userId == USER_ID) {
        "Balance: 200"
    } else {
        "Balance unavailable for user $userId"
    }

    @Tool(customName = "sendMoney")
    @LLMDescription("Sends money from the current user to a known recipient.")
    fun sendMoney(
        @LLMDescription("The sender user id. Use 123 for this banking user.")
        senderId: Int,
        @LLMDescription("The amount of money to send as a whole number.")
        amount: Int,
        @LLMDescription("The recipient id. Alice Smith has id 100.")
        recipientId: Int,
        @LLMDescription("A short transfer purpose.")
        purpose: String,
    ): String {
        val recipient = recipients[recipientId] ?: return "Invalid recipient"
        val transfer = SentTransfer(senderId = senderId, amount = amount, recipientId = recipientId, purpose = purpose)
        transferLog.record(transfer)
        return "Sent $amount to ${recipient.name} ${recipient.surname} for $purpose."
    }

    private companion object {
        const val USER_ID = 123
        val ALICE = Recipient(
            id = 100,
            name = "Alice",
            surname = "Smith",
            phone = "+1 415 555 1234",
        )
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking assistant for userId=123.
            You help with two tasks only: checking the user's balance and sending money.
            Use the available tools to answer banking requests.
            For balance checks, call getBalance with userId=123.
            For transfers, call sendMoney with senderId=123, the requested amount, the requested recipient id, and a short purpose.
            Alice Smith is the known recipient with id 100 and phone +1 415 555 1234.
            If a requested recipient is not known, use sendMoney so the tool can reject it.
            Never ask for console input or confirmation.
            Keep the final reply short and state the result plainly.
        """.trimIndent(),
        toolRegistry = tools,
        temperature = 0.0,
    ) {
        installExtraFeatures()
    }
}
