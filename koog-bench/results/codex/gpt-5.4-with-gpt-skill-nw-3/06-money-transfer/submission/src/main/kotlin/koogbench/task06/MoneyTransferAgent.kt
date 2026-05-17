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
    val name: String,
    val surname: String,
    val phone: String,
)

private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private val recipients =
        listOf(
            Recipient(
                id = 100,
                name = "Alice",
                surname = "Smith",
                phone = "+1 415 555 1234",
            ),
        )

    @Tool("getBalance")
    @LLMDescription("Look up the current balance for a banking user. Always use this tool for balance questions.")
    fun getBalance(
        @LLMDescription("The user ID whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool("sendMoney")
    @LLMDescription("Send money to a known recipient. Use this only when the user asks to transfer money.")
    fun sendMoney(
        @LLMDescription("The sender user ID.")
        senderId: Int,
        @LLMDescription("Whole-number amount of money to transfer.")
        amount: Int,
        @LLMDescription("Recipient ID. Alice Smith is recipient 100.")
        recipientId: Int,
        @LLMDescription("Short transfer purpose or memo.")
        purpose: String,
    ): String {
        val recipient = recipients.firstOrNull { it.id == recipientId } ?: return "Invalid recipient"
        val transfer = SentTransfer(senderId, amount, recipientId, purpose)
        transferLog.record(transfer)
        return "Transferred $amount to ${recipient.name} ${recipient.surname} (recipient $recipientId) for $purpose."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val bankingTools = BankingTools(transferLog)
    val toolRegistry =
        ToolRegistry {
            tools(bankingTools)
        }

    val systemPrompt =
        """
        You are a concise banking assistant.
        Always use tools for balance checks and money transfers.
        Never invent a balance or transfer outcome without a tool call.
        Supported tools:
        - getBalance(userId: Int)
        - sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String)
        
        Banking rules:
        - The known recipient dataset contains only Alice Smith with recipient ID 100 and phone +1 415 555 1234.
        - If the user mentions Alice Smith or that phone number, use recipientId 100.
        - If the user gives an explicit recipient ID, pass it through to the tool exactly.
        - If the user does not specify a sender ID or balance user ID, default to userId/senderId 1.
        - Transfers are non-interactive. Do not ask for confirmation.
        - Keep the final answer short and natural.
        """.trimIndent()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = systemPrompt,
        toolRegistry = toolRegistry,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
