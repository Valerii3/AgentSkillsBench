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
        synchronized(transfers) {
            transfers += t
        }
    }

    fun all(): List<SentTransfer> =
        synchronized(transfers) {
            transfers.toList()
        }
}

private data class Recipient(
    val id: Int,
    val fullName: String,
    val phone: String,
)

@LLMDescription("Banking tools for balance lookups and money transfers.")
public class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private val knownRecipients = mapOf(
        100 to Recipient(
            id = 100,
            fullName = "Alice Smith",
            phone = "+1 415 555 1234",
        ),
    )

    @Tool(customName = "getBalance")
    @LLMDescription("Returns the current balance for a user.")
    fun getBalance(
        @LLMDescription("The user id whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is 200."

    @Tool(customName = "sendMoney")
    @LLMDescription("Sends money to a known recipient id and records successful transfers.")
    fun sendMoney(
        @LLMDescription("The sender user id.")
        senderId: Int,
        @LLMDescription("The amount of money to send as a whole number.")
        amount: Int,
        @LLMDescription("The recipient id. Only known recipient ids are valid.")
        recipientId: Int,
        @LLMDescription("The transfer purpose or memo.")
        purpose: String,
    ): String {
        val recipient = knownRecipients[recipientId]
            ?: return "Invalid recipient: $recipientId."

        val transfer = SentTransfer(
            senderId = senderId,
            amount = amount,
            recipientId = recipientId,
            purpose = purpose,
        )
        transferLog.record(transfer)

        return "Transfer successful: sent $amount from user $senderId to ${recipient.fullName} (id $recipientId) for \"$purpose\"."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        toolRegistry = toolRegistry,
        systemPrompt =
            """
            You are a banking assistant.
            
            Handle only two banking actions:
            - balance checks
            - money transfers
            
            Rules:
            - Use the available tools instead of inventing balances or transfer results.
            - For balance requests, call getBalance with the user's id.
            - For transfer requests, call sendMoney with senderId, amount, recipientId, and purpose.
            - Recipient id 100 refers to Alice Smith. Unknown ids must be rejected by the tool.
            - Do not ask for confirmation. Complete the transfer in a single turn.
            - After the tool returns, answer with a short natural-language summary.
            - If the request is not about balance or transfer, briefly say you can help with balance checks and sending money.
            """.trimIndent(),
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
