package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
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
    private val entries = mutableListOf<SentTransfer>()

    @Synchronized
    fun record(t: SentTransfer) {
        entries += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = entries.toList()
}

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val knownRecipients = listOf(
    Recipient(
        id = 100,
        name = "Alice",
        surname = "Smith",
        phone = "+1 415 555 1234",
    ),
)

class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    fun getBalance(userId: Int): String = "Balance for user $userId: 200"

    @Tool
    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        val recipient = knownRecipients.firstOrNull { it.id == recipientId }
            ?: return "Invalid recipient"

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
    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    val recipientFacts = knownRecipients.joinToString(separator = "\n") { recipient ->
        "Recipient ${recipient.id}: ${recipient.name} ${recipient.surname}, phone ${recipient.phone}"
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking assistant for user 1.
            Use tools for every balance lookup and money transfer.
            For balance requests, call getBalance with userId=1.
            For transfer requests, call sendMoney with senderId=1, the requested amount, the resolved recipientId, and a short purpose.
            Known recipients:
            $recipientFacts
            If the user refers to Alice Smith or +1 415 555 1234, use recipientId=100.
            If the user provides an unknown recipient id such as 999, still call sendMoney so validation happens in the tool.
            After receiving a tool result, reply with one short natural-language sentence and do not ask for confirmation.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }
}
