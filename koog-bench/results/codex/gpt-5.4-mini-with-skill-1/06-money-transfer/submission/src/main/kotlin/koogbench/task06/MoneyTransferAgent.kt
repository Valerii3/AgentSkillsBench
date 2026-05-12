package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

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

private object RecipientDirectory {
    const val knownRecipientId = 100
    const val knownRecipientName = "Alice"
    const val knownRecipientSurname = "Smith"
    const val knownRecipientPhone = "+1 415 555 1234"

    fun isKnownRecipient(recipientId: Int): Boolean = recipientId == knownRecipientId
}

@LLMDescription("Banking tools for checking balance and sending money")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool(customName = "getBalance")
    @LLMDescription("Look up the balance for a user")
    fun getBalance(userId: Int): String {
        return "Balance for user $userId: 200"
    }

    @Tool(customName = "sendMoney")
    @LLMDescription("Send money to a known recipient")
    fun sendMoney(
        senderId: Int,
        amount: Int,
        recipientId: Int,
        purpose: String,
    ): String {
        if (!RecipientDirectory.isKnownRecipient(recipientId)) {
            return "Invalid recipient: recipient $recipientId is not allowed"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )

        return "Sent $amount to ${RecipientDirectory.knownRecipientName} ${RecipientDirectory.knownRecipientSurname} for $purpose."
    }
}

private fun defaultMoneyTransferModel(): LLModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Temperature,
        LLMCapability.Tools,
    ),
    contextLength = 128_000L,
    maxOutputTokens = 4_096L,
)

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
        llmModel = defaultMoneyTransferModel(),
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a concise banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            Never ask for confirmation; answer briefly and naturally.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }
}
