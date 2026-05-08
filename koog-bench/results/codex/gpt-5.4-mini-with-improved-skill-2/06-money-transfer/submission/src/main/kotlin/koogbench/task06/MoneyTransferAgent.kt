package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.withSystemPrompt
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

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

@LLMDescription("Tools for checking account balance and sending money to a known recipient.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool(customName = "getBalance")
    @LLMDescription("Return the balance for a user account. Use this for balance inquiries. The response contains 200.")
    fun getBalance(
        @LLMDescription("The user id whose balance should be retrieved.")
        userId: Int,
    ): String = "Balance for user $userId: 200 USD"

    @Tool(customName = "sendMoney")
    @LLMDescription("Send money from a sender to a recipient. Validates the recipient id against the known recipient dataset and records successful transfers.")
    fun sendMoney(
        @LLMDescription("The sender's user id.")
        senderId: Int,
        @LLMDescription("The amount to transfer in whole dollars.")
        amount: Int,
        @LLMDescription("The recipient's id. Only 100 is valid.")
        recipientId: Int,
        @LLMDescription("Why the transfer is being sent.")
        purpose: String,
    ): String {
        return if (recipientId == 100) {
            transferLog.record(
                SentTransfer(
                    senderId = senderId,
                    amount = amount,
                    recipientId = recipientId,
                    purpose = purpose,
                ),
            )
            "Transfer sent: $amount to Alice Smith (100) for '$purpose'."
        } else {
            "Invalid recipient"
        }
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

    val agentConfig = withSystemPrompt(
        prompt = """
            You are a banking assistant.
            The current user id is 1.
            Use getBalance for balance questions.
            Use sendMoney for transfer requests.
            The only valid recipient is id 100, Alice Smith.
            Never ask for confirmation or stdin input.
            Keep responses short and natural.
        """.trimIndent(),
        maxAgentIterations = 8,
    )

    val service = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )

    return runBlocking {
        service.createAgent()
    }
}
