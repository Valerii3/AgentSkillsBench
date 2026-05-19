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
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLMCapability

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers.add(t)
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

@LLMDescription("Banking tools for checking balance and sending money")
class BankingTools(private val transferLog: TransferLog) : ToolSet {

    companion object {
        // Known recipient: Alice Smith with ID 100
        private val KNOWN_RECIPIENTS = mapOf(
            100 to "Alice Smith"
        )
    }

    @Tool
    @LLMDescription("Check the account balance for a user")
    fun getBalance(
        @LLMDescription("The user ID") userId: Int
    ): String {
        // Return a balance response containing "200"
        return "User $userId balance: 200"
    }

    @Tool
    @LLMDescription("Send money to a known recipient")
    fun sendMoney(
        @LLMDescription("The sender's user ID") senderId: Int,
        @LLMDescription("The amount to send") amount: Int,
        @LLMDescription("The recipient's user ID") recipientId: Int,
        @LLMDescription("The purpose of the transfer") purpose: String
    ): String {
        // Validate recipient
        if (!KNOWN_RECIPIENTS.containsKey(recipientId)) {
            return "Invalid recipient"
        }

        // Record the transfer
        val transfer = SentTransfer(senderId, amount, recipientId, purpose)
        transferLog.record(transfer)

        val recipientName = KNOWN_RECIPIENTS[recipientId] ?: "Unknown"
        return "Successfully transferred $$amount to $recipientName (ID: $recipientId) for: $purpose"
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

    // Create a mock LLModel for the agent; executor will handle actual LLM interactions
    val mockModel = LLModel(
        provider = LLMProvider.OpenAI,
        id = "mock-banking-model",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Temperature,
            LLMCapability.Tools
        ),
        contextLength = 128_000L,
        maxOutputTokens = null
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = mockModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful banking assistant. You can check account balances and send money to known recipients. Always be helpful and accurate.",
        maxIterations = 10,
        installFeatures = installExtraFeatures
    )
}
