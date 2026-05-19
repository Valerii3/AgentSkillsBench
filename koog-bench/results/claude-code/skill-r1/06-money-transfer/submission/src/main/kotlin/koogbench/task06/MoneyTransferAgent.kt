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

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers.add(t)
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

@LLMDescription("Banking operations")
class BankingTools(private val transferLog: TransferLog) : ToolSet {

    @Tool
    @LLMDescription("Get the account balance for a user")
    fun getBalance(
        @LLMDescription("User ID") userId: Int
    ): String {
        return "Current balance for user $userId: 200"
    }

    @Tool
    @LLMDescription("Send money to a recipient")
    fun sendMoney(
        @LLMDescription("Sender user ID") senderId: Int,
        @LLMDescription("Amount to send") amount: Int,
        @LLMDescription("Recipient user ID") recipientId: Int,
        @LLMDescription("Purpose of transfer") purpose: String
    ): String {
        if (recipientId == 100) {
            val transfer = SentTransfer(senderId, amount, recipientId, purpose)
            transferLog.record(transfer)
            return "Successfully sent $$amount to recipient $recipientId for: $purpose"
        } else {
            return "Invalid recipient"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
You are a helpful banking assistant. You can help users check their account balance and send money to known recipients.
Always use the available tools to help the user with their banking needs.
""".trimIndent()

    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = systemPrompt,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        maxIterations = 20
    ) {
        installExtraFeatures()
    }
}
