package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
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

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = transfers.toList()
}

@LLMDescription("Banking tools for checking balances and sending money to a known recipient.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    private companion object {
        const val VALID_RECIPIENT_ID = 100
    }

    @Tool
    @LLMDescription("Look up the balance for a user account.")
    fun getBalance(
        @LLMDescription("The user identifier whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is 200"

    @Tool
    @LLMDescription("Send money from one user to the known recipient with id 100.")
    fun sendMoney(
        @LLMDescription("The sender's user identifier.")
        senderId: Int,
        @LLMDescription("The amount to transfer.")
        amount: Int,
        @LLMDescription("The recipient's user identifier. Only 100 is valid.")
        recipientId: Int,
        @LLMDescription("The transfer purpose or memo.")
        purpose: String,
    ): String {
        if (recipientId != VALID_RECIPIENT_ID) {
            return "Invalid recipient: $recipientId"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Transfer of $amount to recipient $recipientId completed successfully"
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a concise banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            Only recipient 100 (Alice Smith, +1 415 555 1234) is valid.
            Reply in one short natural-language sentence.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
