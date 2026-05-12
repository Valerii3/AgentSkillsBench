package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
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
private const val KNOWN_RECIPIENT_NAME = "Alice"
private const val KNOWN_RECIPIENT_SURNAME = "Smith"

@LLMDescription("Banking tools for balance checks and transfers.")
class BankingToolSet(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool("getBalance")
    @LLMDescription("Return the current account balance for a user.")
    fun getBalance(
        @LLMDescription("The user identifier")
        userId: Int,
    ): String = "Balance for user $userId is 200."

    @Tool("sendMoney")
    @LLMDescription("Send money to a known recipient after validating the recipient id.")
    fun sendMoney(
        @LLMDescription("The sender identifier")
        senderId: Int,
        @LLMDescription("The amount to transfer")
        amount: Int,
        @LLMDescription("The recipient identifier")
        recipientId: Int,
        @LLMDescription("The transfer purpose")
        purpose: String,
    ): String {
        if (recipientId != KNOWN_RECIPIENT_ID) {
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
        return "Sent $amount to $KNOWN_RECIPIENT_NAME $KNOWN_RECIPIENT_SURNAME."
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
        systemPrompt = "You are a concise banking assistant. Use getBalance for balance questions and sendMoney for transfer requests. Keep responses short and natural.",
        temperature = 0.0,
        maxIterations = 8,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
