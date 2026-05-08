package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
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

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val knownRecipients = mapOf(
    100 to Recipient(
        id = 100,
        name = "Alice",
        surname = "Smith",
        phone = "+1 415 555 1234",
    ),
)

@LLMDescription("Banking tools for checking balances and sending money")
class BankingToolSet(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool("getBalance")
    @LLMDescription("Look up a user's balance")
    fun getBalance(
        @LLMDescription("The user identifier")
        userId: Int,
    ): String = "User $userId balance: 200"

    @Tool("sendMoney")
    @LLMDescription("Send money to a known recipient")
    fun sendMoney(
        @LLMDescription("The sender identifier")
        senderId: Int,
        @LLMDescription("The amount to transfer")
        amount: Int,
        @LLMDescription("The recipient identifier")
        recipientId: Int,
        @LLMDescription("The transfer purpose")
        purpose: String,
    ): String {
        val recipient = knownRecipients[recipientId]
            ?: return "Invalid recipient"

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )

        return "Sent $amount to ${recipient.name} ${recipient.surname} for $purpose"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(BankingToolSet(transferLog).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a concise banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            Treat recipient id 100 as the only valid recipient.
            Use senderId 1 for the current user unless the user explicitly provides another sender id.
            Keep responses short and natural.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 8,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
