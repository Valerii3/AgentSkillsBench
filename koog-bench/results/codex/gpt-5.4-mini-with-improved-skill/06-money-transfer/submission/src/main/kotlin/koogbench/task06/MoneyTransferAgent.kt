package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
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

private const val KNOWN_RECIPIENT_ID = 100
private const val DEFAULT_SENDER_ID = 1

@LLMDescription("Banking tools for checking account balances and sending money.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool
    @LLMDescription("Look up the balance for a user account. Returns text containing 200.")
    fun getBalance(
        @LLMDescription("The user account identifier.") userId: Int,
    ): String = "Balance for user $userId is 200."

    @Tool
    @LLMDescription("Send money to a known recipient. Validates the recipient ID and records successful transfers.")
    fun sendMoney(
        @LLMDescription("The sender's user identifier.") senderId: Int,
        @LLMDescription("The amount to transfer as a whole number.") amount: Int,
        @LLMDescription("The recipient's identifier.") recipientId: Int,
        @LLMDescription("Why the transfer is being sent.") purpose: String,
    ): String {
        if (recipientId != KNOWN_RECIPIENT_ID) {
            return "Invalid recipient"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )

        return "Transfer of $amount to recipient $recipientId completed."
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
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a banking assistant.
            Use getBalance for balance questions and sendMoney for transfer requests.
            The only known recipient is Alice Smith with id $KNOWN_RECIPIENT_ID.
            Use senderId $DEFAULT_SENDER_ID unless the user explicitly provides another sender id.
            Keep responses short, natural, and direct.
            Never ask for confirmation or use stdin.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
