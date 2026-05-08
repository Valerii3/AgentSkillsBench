package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers.add(t)
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private val RECIPIENTS = mapOf(
    100 to mapOf("name" to "Alice", "surname" to "Smith", "phone" to "+1 415 555 1234")
)

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = GraphAIAgent.builder<String, String>(executor)
        .name("BankingAgent")
        .transform { input -> input }
        .build()

    // Register getBalance tool
    agent.registerTool("getBalance", "Get the balance for a user account") { userId: Int ->
        "Balance for user $userId: 200"
    }

    // Register sendMoney tool
    agent.registerTool("sendMoney", "Send money to a recipient") { senderId: Int, amount: Int, recipientId: Int, purpose: String ->
        if (RECIPIENTS.containsKey(recipientId)) {
            val transfer = SentTransfer(senderId, amount, recipientId, purpose)
            transferLog.record(transfer)
            "Successfully sent $amount to recipient $recipientId for: $purpose"
        } else {
            "Invalid recipient"
        }
    }

    agent.installExtraFeatures()

    return agent
}
