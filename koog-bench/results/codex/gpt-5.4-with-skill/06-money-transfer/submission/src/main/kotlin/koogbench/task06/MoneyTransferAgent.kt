package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val DEFAULT_USER_ID = 1
private const val KNOWN_BALANCE = 200
private const val KNOWN_RECIPIENT_ID = 100
private const val UNKNOWN_RECIPIENT_ID = -1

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

@LLMDescription("Banking tools for balance checks and money transfers.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool
    @LLMDescription("Look up the user's balance.")
    fun getBalance(
        @LLMDescription("User ID for the account to inspect.") userId: Int,
    ): String = "Balance for user $userId is $KNOWN_BALANCE."

    @Tool
    @LLMDescription("Send money to a known recipient by recipient ID.")
    fun sendMoney(
        @LLMDescription("Sender user ID.") senderId: Int,
        @LLMDescription("Amount to transfer as a whole-number amount.") amount: Int,
        @LLMDescription("Recipient ID. Alice Smith is recipient 100.") recipientId: Int,
        @LLMDescription("Short purpose for the transfer.") purpose: String,
    ): String {
        if (recipientId != KNOWN_RECIPIENT_ID) {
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

        return "Sent $amount to Alice Smith (recipient $recipientId) for $purpose."
    }
}

private val systemPrompt =
    """
    You are a banking assistant. Use tools for every balance lookup and every transfer.

    Defaults:
    - If the user does not specify their own user or sender ID, use $DEFAULT_USER_ID.

    Known recipient dataset:
    - $KNOWN_RECIPIENT_ID: Alice Smith, phone +1 415 555 1234

    Tool rules:
    - For balance requests, call getBalance(userId = requested user id or $DEFAULT_USER_ID).
    - For transfers to Alice Smith or phone +1 415 555 1234, call sendMoney with recipientId = $KNOWN_RECIPIENT_ID.
    - If the user gives a numeric recipient ID, pass that ID through to sendMoney so the tool can validate it.
    - If the user names an unknown person and gives no numeric recipient ID, call sendMoney with recipientId = $UNKNOWN_RECIPIENT_ID.
    - For transfers, use the user's requested amount as an integer and a short purpose. If no purpose is provided, use "transfer".

    After tool use, reply with one short natural-language sentence that uses the tool result directly.
    If the tool says "Invalid recipient", include those exact words in your answer.
    Do not ask follow-up questions.
    """.trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tools(BankingTools(transferLog))
        },
        systemPrompt = systemPrompt,
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
