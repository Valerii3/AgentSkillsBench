package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfig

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

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val knownRecipients =
    listOf(
        Recipient(
            id = 100,
            name = "Alice",
            surname = "Smith",
            phone = "+1 415 555 1234",
        ),
    ).associateBy(Recipient::id)

@LLMDescription("Banking tools for reading a balance and sending money to known recipients.")
private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("Returns the current balance for a user account.")
    fun getBalance(
        @LLMDescription("The numeric ID of the user whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is 200."

    @Tool
    @LLMDescription("Sends money from a sender to a known recipient and records successful transfers.")
    fun sendMoney(
        @LLMDescription("The numeric ID of the sender paying from their account.")
        senderId: Int,
        @LLMDescription("The amount of money to send, in whole units.")
        amount: Int,
        @LLMDescription("The numeric ID of the recipient.")
        recipientId: Int,
        @LLMDescription("The purpose or memo for the transfer.")
        purpose: String,
    ): String {
        val recipient = knownRecipients[recipientId] ?: return "Invalid recipient"
        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Sent $amount to ${recipient.name} ${recipient.surname} for $purpose."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry =
        ToolRegistry {
            tool(BankingTools(transferLog))
        }

    return AIAgent(
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        agentConfig =
            benchAgentConfig(
                systemPrompt =
                    """
                    You are a banking assistant.
                    Use the available tools for every balance lookup or transfer request.
                    Available recipient data:
                    - 100: Alice Smith, phone +1 415 555 1234
                    For balance requests, call getBalance with the user's ID and answer briefly.
                    For transfer requests, call sendMoney exactly once with senderId, amount, recipientId, and purpose.
                    Never ask for console confirmation. Keep the final reply short and natural.
                    """.trimIndent(),
                maxIterations = 8,
            ),
    ) {
        installExtraFeatures()
    }
}
