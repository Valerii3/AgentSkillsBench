package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistryBuilder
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

private val contactsById = contactList.associateBy(Contact::id)

@LLMDescription("Tools for listing contacts, checking balances and exchange rates, and sending money.")
class MoneyTransferTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("Returns the contact list for the user as one contact per line.")
    fun getContacts(
        @LLMDescription("The user id whose contacts should be listed.") userId: Int,
    ): String = contactList.joinToString("\n") { contact ->
        "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
    }

    @Tool
    @LLMDescription("Returns the current balance for the user.")
    fun getBalance(
        @LLMDescription("The user id whose balance should be returned.") userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Returns the user's default currency.")
    fun getDefaultCurrency(
        @LLMDescription("The user id whose default currency should be returned.") userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Returns a hardcoded exchange rate for a small set of currency pairs.")
    fun getExchangeRate(
        @LLMDescription("Base currency code.") from: String,
        @LLMDescription("Target currency code.") to: String,
    ): String = when (from.uppercase() to to.uppercase()) {
        "EUR" to "USD" -> "1.10"
        "EUR" to "GBP" -> "0.86"
        "GBP" to "EUR" -> "1.16"
        "USD" to "EUR" -> "0.90"
        else -> "No information"
    }

    @Tool
    @LLMDescription("Sends money to a known contact immediately, without asking for console confirmation.")
    fun sendMoney(
        @LLMDescription("Sender user id.") senderId: Int,
        @LLMDescription("Amount in whole units of the sender's currency.") amount: Int,
        @LLMDescription("Recipient contact id.") recipientId: Int,
        @LLMDescription("Short transfer purpose.") purpose: String,
    ): String {
        if (recipientId !in contactsById) {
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
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a banking assistant for userId=123.
        Use the available tools to answer balance and exchange-rate questions.
        For transfers, do not ask for console confirmation and do not request interactive input.
        If a recipient id is known, call sendMoney immediately.
        Keep the final response concise.
    """.trimIndent()

    val toolRegistry = ToolRegistryBuilder()
        .tools(MoneyTransferTools(transferLog))
        .build()

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = systemPrompt,
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
