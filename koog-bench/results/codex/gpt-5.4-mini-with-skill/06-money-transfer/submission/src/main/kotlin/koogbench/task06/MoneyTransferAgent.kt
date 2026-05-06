package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.core.agent.GraphAIAgent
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

private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("Return the account balance for a user.")
    fun getBalance(
        @LLMDescription("The user ID whose balance should be checked") userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool
    @LLMDescription("Send money to a known recipient.")
    fun sendMoney(
        @LLMDescription("The sender user ID") senderId: Int,
        @LLMDescription("The amount to send") amount: Int,
        @LLMDescription("The recipient user ID") recipientId: Int,
        @LLMDescription("The payment purpose") purpose: String,
    ): String {
        if (recipientId != 100) {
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

        return "Transfer sent successfully to recipient $recipientId"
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
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a concise banking assistant.
            Use tools for balance checks and money transfers.
            For transfers, only send to known recipient ID 100.
            Reply briefly with the result in natural language.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
