package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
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

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

data class Contact(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

@LLMDescription("Tools for listing contacts, checking balances, looking up currencies, and sending money.")
class MoneyTransferTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("List available contacts for the user as one contact per line.")
    fun getContacts(
        @LLMDescription("The ID of the current user.")
        userId: Int,
    ): String {
        return contactList.joinToString("\n") { contact ->
            "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
        }
    }

    @Tool
    @LLMDescription("Get the account balance for a user.")
    fun getBalance(
        @LLMDescription("The ID of the current user.")
        userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Get the default account currency for a user.")
    fun getDefaultCurrency(
        @LLMDescription("The ID of the current user.")
        userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Get a hardcoded exchange rate between two currencies.")
    fun getExchangeRate(
        @LLMDescription("The source currency code.")
        from: String,
        @LLMDescription("The target currency code.")
        to: String,
    ): String {
        val key = from.uppercase() to to.uppercase()
        val rate = exchangeRates[key] ?: return "No information"
        return "1 ${key.first} = $rate ${key.second}"
    }

    @Tool
    @LLMDescription("Send money immediately to a contact if the recipient exists.")
    fun sendMoney(
        @LLMDescription("The sender user ID.")
        senderId: Int,
        @LLMDescription("The amount of money to transfer as an integer.")
        amount: Int,
        @LLMDescription("The recipient contact ID.")
        recipientId: Int,
        @LLMDescription("The purpose of the transfer.")
        purpose: String,
    ): String {
        if (contactList.none { it.id == recipientId }) {
            return "Invalid recipient."
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )
        return "Money was sent."
    }

    private companion object {
        val exchangeRates = mapOf(
            ("EUR" to "EUR") to "1.0",
            ("USD" to "USD") to "1.0",
            ("GBP" to "GBP") to "1.0",
            ("SEK" to "SEK") to "1.0",
            ("HUF" to "HUF") to "1.0",
            ("EUR" to "USD") to "1.08",
            ("USD" to "EUR") to "0.93",
            ("EUR" to "GBP") to "0.86",
            ("GBP" to "EUR") to "1.16",
            ("EUR" to "SEK") to "11.50",
            ("SEK" to "EUR") to "0.087",
            ("EUR" to "HUF") to "390.0",
            ("HUF" to "EUR") to "0.00256",
        )
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolSet = MoneyTransferTools(transferLog)

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You are a banking assistant.
            Use the provided tools to answer questions about contacts, balances, currencies, and transfers.
            Never ask for console input and never wait for user confirmation.
            When the user requests a transfer and the necessary details are available, call sendMoney immediately.
            If a recipient is unknown, call sendMoney with the requested recipient id so the tool can report the error.
            Keep final answers short and include tool results.
        """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tools(toolSet)
        },
        strategy = chatAgentStrategy(),
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
