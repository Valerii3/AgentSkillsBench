package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
data class Contact(val id: Int, val name: String, val surname: String? = null, val phoneNumber: String)

val contactList: List<Contact> = listOf(
    Contact(100, "Alice",   "Smith",    "+1 415 555 1234"),
    Contact(101, "Bob",     "Johnson",  "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel",  "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel",  "Garcia",   "+34 612 345 678"),
)
private val contactMap = contactList.associateBy { it.id }

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val sent = mutableListOf<SentTransfer>()
    fun record(t: SentTransfer) { sent += t }
    fun all(): List<SentTransfer> = sent.toList()
}

@LLMDescription("Banking tools for money transfer and account info")
class MoneyTransferTools(private val log: TransferLog) : ToolSet {
    @Tool
    @LLMDescription("Sends money. Returns 'Money was sent.' on success, 'Invalid recipient.' otherwise.")
    fun sendMoney(
        @LLMDescription("sender") senderId: Int,
        @LLMDescription("amount") amount: Int,
        @LLMDescription("recipient") recipientId: Int,
        @LLMDescription("purpose") purpose: String,
    ): String {
        contactMap[recipientId] ?: return "Invalid recipient."
        log.record(SentTransfer(senderId, amount, recipientId, purpose))
        return "Money was sent."
    }

    @Tool @LLMDescription("Retrieves contacts.")
    fun getContacts(@LLMDescription("user") userId: Int): String =
        contactList.joinToString("\n") { "${it.id}: ${it.name} ${it.surname ?: ""} (${it.phoneNumber})" }

    @Tool @LLMDescription("Returns balance.")
    fun getBalance(@LLMDescription("user") userId: Int): String = "Balance: 200.0 EUR"

    @Tool @LLMDescription("Returns default currency.")
    fun getDefaultCurrency(@LLMDescription("user") userId: Int): String = "EUR"

    @Tool @LLMDescription("Exchange rate.")
    fun getExchangeRate(
        @LLMDescription("from") from: String,
        @LLMDescription("to") to: String,
    ): String = when (from to to) {
        "EUR" to "USD" -> "1.1"
        "EUR" to "GBP" -> "0.86"
        "GBP" to "EUR" -> "1.16"
        "USD" to "EUR" -> "0.9"
        else -> "No information about exchange rate available."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val registry = ToolRegistry { tools(MoneyTransferTools(transferLog).asTools()) }
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking assistant for user 123. Use tools to fulfill requests.
        """.trimIndent(),
        temperature = 0.0,
        toolRegistry = registry,
    ) {
        installExtraFeatures()
    }
}
