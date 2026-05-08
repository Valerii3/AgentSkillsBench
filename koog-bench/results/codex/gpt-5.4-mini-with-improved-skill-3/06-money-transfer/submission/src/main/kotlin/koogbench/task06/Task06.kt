package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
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

@LLMDescription("Banking tools for checking balances and sending money to known recipients.")
private class BankingToolSet(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool("getBalance")
    @LLMDescription("Look up the account balance for the given user id. Returns text containing 200.")
    fun getBalance(
        @LLMDescription("The user account identifier.")
        userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool("sendMoney")
    @LLMDescription("Send money from the sender to a known recipient. Records successful transfers and returns a success message. If the recipient id is unknown, returns text containing Invalid recipient and does not record anything.")
    fun sendMoney(
        @LLMDescription("The sender account identifier.")
        senderId: Int,
        @LLMDescription("The transfer amount in whole units.")
        amount: Int,
        @LLMDescription("The recipient account identifier.")
        recipientId: Int,
        @LLMDescription("The purpose or memo for the transfer.")
        purpose: String,
    ): String {
        val recipient = knownRecipients[recipientId] ?: return "Invalid recipient: $recipientId"
        val transfer = SentTransfer(
            senderId = senderId,
            amount = amount,
            recipientId = recipientId,
            purpose = purpose,
        )
        transferLog.record(transfer)
        return "Sent $amount to ${recipient.name} ${recipient.surname} (id ${recipient.id})."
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
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        systemPrompt = """
            You are a banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            Transfers must be non-interactive: never ask for confirmation or stdin.
            Reply briefly in natural language and include the result of any tool call.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
