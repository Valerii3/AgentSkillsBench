package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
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

private val contactsById = contactList.associateBy(Contact::id)

@LLMDescription("Banking tools for listing contacts, reading balances, checking FX, and sending money.")
class MoneyTransferTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool
    @LLMDescription("Returns all known contacts for the user as one contact per line.")
    fun getContacts(
        @LLMDescription("The user id whose contacts should be listed.") userId: Int,
    ): String {
        return contactList.joinToString("\n") { contact ->
            "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
        }
    }

    @Tool
    @LLMDescription("Returns the account balance for the given user.")
    fun getBalance(
        @LLMDescription("The user id whose balance should be returned.") userId: Int,
    ): String = "Balance: 200.0 EUR"

    @Tool
    @LLMDescription("Returns the default currency for the given user.")
    fun getDefaultCurrency(
        @LLMDescription("The user id whose default currency should be returned.") userId: Int,
    ): String = "EUR"

    @Tool
    @LLMDescription("Returns a hardcoded exchange rate between two currencies.")
    fun getExchangeRate(
        @LLMDescription("The base currency code.") from: String,
        @LLMDescription("The target currency code.") to: String,
    ): String = when (from.uppercase() to to.uppercase()) {
        "EUR" to "USD" -> "1.10"
        "EUR" to "GBP" -> "0.86"
        "GBP" to "EUR" -> "1.16"
        "USD" to "EUR" -> "0.90"
        else -> "No information"
    }

    @Tool
    @LLMDescription("Sends money to a contact immediately without asking for confirmation.")
    fun sendMoney(
        @LLMDescription("Sender user id.") senderId: Int,
        @LLMDescription("Whole-number amount to transfer.") amount: Int,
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

    val agentConfig = AIAgentConfig(
        prompt = prompt("money-transfer-agent") {
            system(
                """
                You are a banking assistant for userId=123.
                Use the available tools to answer the request.
                Do not ask follow-up questions or confirmations.
                For balance requests, call getBalance with userId=123.
                For contact lookups, call getContacts with userId=123.
                For money transfers, identify the intended contact from the contact list and then call sendMoney with senderId=123.
                Transfers are immediate and non-interactive.
                If no matching recipient exists, still call sendMoney with recipientId=-1 so the tool can return Invalid recipient.
                After using tools, return the tool result clearly.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4o,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = singleRunStrategy(),
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
