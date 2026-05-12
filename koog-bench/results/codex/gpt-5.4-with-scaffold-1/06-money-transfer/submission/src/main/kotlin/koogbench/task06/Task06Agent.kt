package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.dsl.prompt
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

private object Recipients {
    const val aliceId = 100

    fun isKnownRecipient(recipientId: Int): Boolean = recipientId == aliceId
}

private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool(customName = "getBalance")
    @LLMDescription("Get the account balance for a user ID.")
    fun getBalance(
        @LLMDescription("The user ID whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is 200 USD."

    @Tool(customName = "sendMoney")
    @LLMDescription("Send money from a sender to a known recipient for a stated purpose.")
    fun sendMoney(
        @LLMDescription("The sender user ID.")
        senderId: Int,
        @LLMDescription("The amount of money to transfer as a whole number.")
        amount: Int,
        @LLMDescription("The recipient user ID. Only recipient 100 is valid.")
        recipientId: Int,
        @LLMDescription("The purpose of the transfer.")
        purpose: String,
    ): String {
        if (!Recipients.isKnownRecipient(recipientId)) {
            return "Invalid recipient: $recipientId."
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )

        return "Transfer successful: sent $amount USD from user $senderId to recipient $recipientId for $purpose."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a banking assistant.
        Use the available tools to answer every balance inquiry or transfer request.
        Never invent a balance or transfer result without calling the matching tool.
        For balance checks, call getBalance.
        For transfers, call sendMoney exactly once with the senderId, amount, recipientId, and purpose you infer from the user request.
        Recipient ID 100 belongs to Alice Smith. Unknown recipient IDs must be rejected by the tool.
        Do not ask for confirmation. Return a short natural language answer based on the tool result.
    """.trimIndent()

    val config = AIAgentConfig(
        prompt = prompt("task06-money-transfer") {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
