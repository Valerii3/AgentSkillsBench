package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        synchronized(transfers) {
            transfers += t
        }
    }

    fun all(): List<SentTransfer> =
        synchronized(transfers) {
            transfers.toList()
        }
}

data class Contact(val id: Int, val name: String, val surname: String, val phone: String)

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

@LLMDescription("Banking tools for contacts, balances, exchange rates, and money transfers.")
class MoneyTransferTools(private val transferLog: TransferLog) : ToolSet {
    @Tool
    @LLMDescription("Returns the caller's saved contacts as one contact per line.")
    fun getContacts(
        @LLMDescription("The current user's numeric identifier.")
        userId: Int,
    ): String {
        return contactList.joinToString("\n") { contact ->
            "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
        }
    }

    @Tool
    @LLMDescription("Returns the current balance for the given user.")
    fun getBalance(
        @LLMDescription("The current user's numeric identifier.")
        userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Returns the default currency of the given user.")
    fun getDefaultCurrency(
        @LLMDescription("The current user's numeric identifier.")
        userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Returns a hardcoded exchange rate between two currencies.")
    fun getExchangeRate(
        @LLMDescription("Source currency code such as EUR.")
        from: String,
        @LLMDescription("Target currency code such as USD.")
        to: String,
    ): String {
        val normalizedFrom = from.uppercase()
        val normalizedTo = to.uppercase()

        val rate = exchangeRates[normalizedFrom to normalizedTo] ?: return "No information"
        return "1 $normalizedFrom = $rate $normalizedTo"
    }

    @Tool
    @LLMDescription("Sends money immediately without asking for confirmation.")
    fun sendMoney(
        @LLMDescription("The sender's numeric user identifier.")
        senderId: Int,
        @LLMDescription("The integer amount to transfer.")
        amount: Int,
        @LLMDescription("The recipient contact identifier.")
        recipientId: Int,
        @LLMDescription("The transfer purpose or note.")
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

    private companion object {
        val exchangeRates = mapOf(
            ("EUR" to "USD") to "1.08",
            ("USD" to "EUR") to "0.93",
            ("EUR" to "GBP") to "0.85",
            ("GBP" to "EUR") to "1.18",
            ("EUR" to "SEK") to "11.40",
            ("SEK" to "EUR") to "0.09",
            ("EUR" to "HUF") to "395.00",
            ("HUF" to "EUR") to "0.0025",
        )
    }
}

private val moneyTransferModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Temperature,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
    ),
    contextLength = 128_000,
    maxOutputTokens = 16_384,
)

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(MoneyTransferTools(transferLog))
    }

    return AIAgent(
        executor = executor,
        llmModel = moneyTransferModel,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a banking assistant for the authenticated user with id 123.
            You must be non-interactive: never ask for confirmation before calling sendMoney.
            Use tools for balances, contacts, exchange rates, and transfers.
            When a user asks to transfer money, resolve the recipient from contacts if needed and call sendMoney exactly once.
            When the user asks about their balance, call getBalance with userId 123.
            When the user asks about their default currency, call getDefaultCurrency with userId 123.
            If the recipient does not exist, call sendMoney anyway with the requested recipient id so the tool can return the validation error.
            Keep the final answer concise and grounded in tool results.
        """.trimIndent(),
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
