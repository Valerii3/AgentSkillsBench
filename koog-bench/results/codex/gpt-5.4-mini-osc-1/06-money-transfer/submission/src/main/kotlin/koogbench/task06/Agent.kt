package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.ollama.OllamaModels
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

@LLMDescription("Money transfer tools for listing contacts, checking balances, and sending money.")
class MoneyTransferTools(
    private val transferLog: TransferLog,
) : ToolSet {
    val contactList = listOf(
        Contact(100, "Alice", "Smith", "+1 415 555 1234"),
        Contact(101, "Bob", "Johnson", "+49 151 23456789"),
        Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
        Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
        Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
    )

    private val exchangeRates = mapOf(
        "EUR" to mapOf(
            "USD" to "1.10",
            "GBP" to "0.86",
            "HUF" to "390.00",
            "SEK" to "11.20",
            "JPY" to "164.00",
            "CHF" to "0.98",
        ),
        "USD" to mapOf(
            "EUR" to "0.91",
            "GBP" to "0.78",
            "HUF" to "354.55",
            "SEK" to "10.18",
            "JPY" to "149.09",
            "CHF" to "0.89",
        ),
        "GBP" to mapOf(
            "EUR" to "1.16",
            "USD" to "1.28",
        ),
        "HUF" to mapOf(
            "EUR" to "0.0026",
        ),
        "SEK" to mapOf(
            "EUR" to "0.0893",
        ),
        "JPY" to mapOf(
            "EUR" to "0.0061",
        ),
        "CHF" to mapOf(
            "EUR" to "1.02",
        ),
    )

    @Tool("getContacts")
    @LLMDescription("Returns the contact list for the requested user.")
    fun getContacts(
        @LLMDescription("The user id making the request.")
        userId: Int,
    ): String = contactList.joinToString("\n") { contact ->
        "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
    }

    @Tool("getBalance")
    @LLMDescription("Returns the current account balance.")
    fun getBalance(
        @LLMDescription("The user id whose balance is requested.")
        userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool("getDefaultCurrency")
    @LLMDescription("Returns the default currency for the requested user.")
    fun getDefaultCurrency(
        @LLMDescription("The user id making the request.")
        userId: Int,
    ): String = "EUR"

    @Tool("getExchangeRate")
    @LLMDescription("Returns a hardcoded exchange rate between two currencies.")
    fun getExchangeRate(
        @LLMDescription("Source currency code.")
        from: String,
        @LLMDescription("Target currency code.")
        to: String,
    ): String {
        val normalizedFrom = from.uppercase()
        val normalizedTo = to.uppercase()
        if (normalizedFrom == normalizedTo) {
            return "1.0"
        }
        return exchangeRates[normalizedFrom]?.get(normalizedTo) ?: "No information"
    }

    @Tool("sendMoney")
    @LLMDescription("Sends money to a known contact without asking for confirmation.")
    fun sendMoney(
        @LLMDescription("Sender user id.")
        senderId: Int,
        @LLMDescription("Amount to send.")
        amount: Int,
        @LLMDescription("Recipient contact id.")
        recipientId: Int,
        @LLMDescription("Purpose of the transfer.")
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
            ),
        )
        return "Money was sent."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(MoneyTransferTools(transferLog).asTools())
    }

    val systemPrompt = """
        You are a banking assistant.
        Use the available tools to answer user requests.
        Never ask for confirmation before sending money.
        If the user asks to send money to a named contact, use the contact list below and call sendMoney immediately.

        Contacts:
        100: Alice Smith
        101: Bob Johnson
        102: Charlie Williams
        103: Daniel Anderson
        104: Daniel Garcia

        Current sender id is 123 unless the user explicitly provides another sender id.
        For balance requests, use getBalance.
        For exchange rate requests, use getExchangeRate.
    """.trimIndent()

    return AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        systemPrompt = systemPrompt,
        temperature = 0.0,
        maxIterations = 10,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
