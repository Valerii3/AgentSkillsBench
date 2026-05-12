package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

data class Contact(val id: Int, val name: String, val surname: String, val phone: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

class MoneyTransferTools(private val transferLog: TransferLog) : ToolSet {
    @Tool
    fun getContacts(userId: Int): String = contactList.joinToString("\n") { "${it.id}: ${it.name} ${it.surname} (${it.phone})" }

    @Tool
    fun getBalance(userId: Int): String = "Balance: 200.0 EUR"

    @Tool
    fun getDefaultCurrency(userId: Int): String = "EUR"

    @Tool
    fun getExchangeRate(from: String, to: String): String = when (from.uppercase() to to.uppercase()) {
        "EUR" to "USD" -> "1.08"
        "USD" to "EUR" -> "0.93"
        "EUR" to "GBP" -> "0.85"
        "GBP" to "EUR" -> "1.18"
        "EUR" to "PLN" -> "4.30"
        "PLN" to "EUR" -> "0.23"
        else -> "No information"
    }

    @Tool
    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (contactList.none { it.id == recipientId }) return "Invalid recipient."
        transferLog.record(SentTransfer(senderId, amount, recipientId, purpose))
        return "Money was sent."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    return GraphAIAgent.create(executor) {
        tools { +MoneyTransferTools(transferLog) }
        installExtraFeatures()
    }
}
