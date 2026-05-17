package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private const val CURRENT_USER_ID = 123
private val knownRecipient = Recipient(
    id = 100,
    name = "Alice",
    surname = "Smith",
    phone = "+1 415 555 1234",
)

@Serializable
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

@LLMDescription("Banking tools for balance lookup and money transfer.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool(customName = "getBalance")
    @LLMDescription("Returns the user's current balance.")
    fun getBalance(
        @LLMDescription("The unique identifier of the user.") userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool(customName = "sendMoney")
    @LLMDescription("Sends money to a known recipient after validating the recipient id.")
    fun sendMoney(
        @LLMDescription("Sender user id.") senderId: Int,
        @LLMDescription("Amount to send.") amount: Int,
        @LLMDescription("Recipient id.") recipientId: Int,
        @LLMDescription("Transfer purpose.") purpose: String,
    ): String {
        if (recipientId != knownRecipient.id) {
            return "Invalid recipient"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )

        return "Transfer sent to ${knownRecipient.name} ${knownRecipient.surname} for $amount."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a banking assistant for user id $CURRENT_USER_ID.
        Use the tools getBalance and sendMoney when the user asks about balance or a transfer.
        The only known recipient is Alice Smith with id 100.
        Be concise and never ask for console input or confirmation.
    """.trimIndent()

    val agentConfig = AIAgentConfig(
        prompt = prompt(id = "money-transfer-agent") {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 5,
    )

    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
