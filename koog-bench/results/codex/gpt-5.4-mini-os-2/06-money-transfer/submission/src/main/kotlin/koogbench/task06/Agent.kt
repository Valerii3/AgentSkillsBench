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
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private data class Contact(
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

@LLMDescription("Money transfer tools for contacts, balances, exchange rates, and transfers.")
class MoneyTransferTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("List all known contacts for the current user.")
    fun getContacts(
        @LLMDescription("Current user identifier")
        userId: Int,
    ): String = contactList.joinToString("\n") { contact ->
        "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
    }

    @Tool
    @LLMDescription("Get the current account balance for the user.")
    fun getBalance(
        @LLMDescription("Current user identifier")
        userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Get the user's default currency.")
    fun getDefaultCurrency(
        @LLMDescription("Current user identifier")
        userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Get a hardcoded exchange rate between two currencies.")
    fun getExchangeRate(
        @LLMDescription("Currency to convert from")
        from: String,
        @LLMDescription("Currency to convert to")
        to: String,
    ): String {
        val rates = mapOf(
            "EUR" to mapOf("USD" to "1.10", "GBP" to "0.85", "HUF" to "390.0", "SEK" to "11.3"),
            "USD" to mapOf("EUR" to "0.91"),
            "GBP" to mapOf("EUR" to "1.18"),
            "HUF" to mapOf("EUR" to "0.0026"),
            "SEK" to mapOf("EUR" to "0.088"),
        )
        return rates[from.uppercase()]?.get(to.uppercase()) ?: "No information"
    }

    @Tool
    @LLMDescription("Send money to a known recipient without any confirmation prompts.")
    fun sendMoney(
        @LLMDescription("Sender account identifier")
        senderId: Int,
        @LLMDescription("Amount to transfer")
        amount: Int,
        @LLMDescription("Recipient contact identifier")
        recipientId: Int,
        @LLMDescription("Transfer purpose")
        purpose: String,
    ): String {
        if (recipientId !in contactList.map { it.id }) {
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
        tools(MoneyTransferTools(transferLog))
    }

    val systemPrompt = """
        You are a banking assistant.
        Use the available tools directly. Never ask for confirmation or interactive input.
        The current user's id is 123 unless the user explicitly provides another id.
        Known contacts are:
        100 Alice Smith
        101 Bob Johnson
        102 Charlie Williams
        103 Daniel Anderson
        104 Daniel Garcia
        For balance questions, call getBalance.
        For exchange-rate questions, call getExchangeRate.
        For contact lookups, call getContacts.
        For transfers, call sendMoney immediately with the best matching recipient id.
    """.trimIndent()

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(OpenAIModels.Chat.GPT4oMini)
        .systemPrompt(systemPrompt)
        .toolRegistry(toolRegistry)
        .maxIterations(10)
        .build()
}
