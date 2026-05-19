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

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

@LLMDescription("Tools for listing bank contacts, checking balances, exchange rates, and sending money.")
class MoneyTransferTools(private val transferLog: TransferLog) : ToolSet {
    @Tool
    @LLMDescription("List the recipient contacts for a user.")
    fun getContacts(
        @LLMDescription("The sender or account owner ID.")
        userId: Int,
    ): String = contactList.joinToString("\n") { contact ->
        "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
    }

    @Tool
    @LLMDescription("Return the account balance for a user.")
    fun getBalance(
        @LLMDescription("The user ID.")
        userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Return the default account currency for a user.")
    fun getDefaultCurrency(
        @LLMDescription("The user ID.")
        userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Return a hardcoded exchange rate for the given currency pair.")
    fun getExchangeRate(
        @LLMDescription("The source currency code.")
        from: String,
        @LLMDescription("The target currency code.")
        to: String,
    ): String {
        val normalizedFrom = from.uppercase()
        val normalizedTo = to.uppercase()
        if (normalizedFrom == normalizedTo) {
            return "1.0"
        }
        val rate = when (normalizedFrom to normalizedTo) {
            "EUR" to "USD" -> 1.10
            "USD" to "EUR" -> 0.91
            "EUR" to "GBP" -> 0.86
            "GBP" to "EUR" -> 1.16
            "EUR" to "CHF" -> 0.97
            "CHF" to "EUR" -> 1.03
            "EUR" to "HUF" -> 390.0
            "HUF" to "EUR" -> 0.0026
            else -> return "No information"
        }
        return rate.toString()
    }

    @Tool
    @LLMDescription("Send money to a contact and record the transfer.")
    fun sendMoney(
        @LLMDescription("The sender ID.")
        senderId: Int,
        @LLMDescription("The amount to send.")
        amount: Int,
        @LLMDescription("The recipient contact ID.")
        recipientId: Int,
        @LLMDescription("The transfer purpose.")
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

    return AIAgent(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        systemPrompt = """
            You are a money transfer assistant.
            Use the available tools to list contacts, check balances, look up exchange rates, and send money.
            Never ask for confirmation or wait for console input.
            When the user requests a transfer, call sendMoney directly.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
