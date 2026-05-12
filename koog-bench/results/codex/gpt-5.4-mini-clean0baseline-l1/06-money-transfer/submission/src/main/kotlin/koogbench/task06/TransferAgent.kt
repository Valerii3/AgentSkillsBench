package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.util.concurrent.CopyOnWriteArrayList

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = CopyOnWriteArrayList<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private data class Recipient(val id: Int, val name: String, val surname: String, val phone: String)

private val knownRecipients = mapOf(
    100 to Recipient(100, "Alice", "Smith", "+1 415 555 1234"),
)

private const val BALANCE_TEXT = "Your balance is 200."

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val systemPrompt = """
        You are a banking assistant.
        Help the user with two operations only:
        - checking their balance
        - sending money to a known recipient

        Use getBalance(userId) when the user asks about their balance.
        Use sendMoney(senderId, amount, recipientId, purpose) when the user wants to transfer money.
        Keep responses short and natural.
        Never ask for confirmation.
        If a transfer fails, explain the failure briefly.
    """.trimIndent()

    val agent = GraphAIAgent(
        executor = executor,
        prompt = systemPrompt,
    ) {
        tool("getBalance") { userId: Int ->
            "$BALANCE_TEXT (userId=$userId)"
        }

        tool("sendMoney") { senderId: Int, amount: Int, recipientId: Int, purpose: String ->
            val recipient = knownRecipients[recipientId]
            if (recipient == null) {
                "Invalid recipient"
            } else {
                transferLog.record(
                    SentTransfer(
                        senderId = senderId,
                        amount = amount,
                        recipientId = recipientId,
                        purpose = purpose,
                    ),
                )
                "Sent $amount to ${recipient.name} ${recipient.surname}."
            }
        }

        installExtraFeatures()
    }

    return agent
}
