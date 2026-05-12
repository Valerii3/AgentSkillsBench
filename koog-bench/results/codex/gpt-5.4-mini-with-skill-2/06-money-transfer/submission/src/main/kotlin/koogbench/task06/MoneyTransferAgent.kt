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

private fun resolveModel(executor: PromptExecutor): LLModel {
    val names = listOf("llmModel", "model", "defaultModel")
    for (name in names) {
        val method = executor.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
        if (method != null) {
            val value = runCatching { method.invoke(executor) }.getOrNull()
            if (value is LLModel) return value
        }
    }

    for (name in names) {
        val field = runCatching { executor::class.java.getDeclaredField(name) }.getOrNull() ?: continue
        field.isAccessible = true
        val value = runCatching { field.get(executor) }.getOrNull()
        if (value is LLModel) return value
    }

    error("PromptExecutor does not expose a usable LLModel")
}

@LLMDescription("Banking tools for checking a balance and sending a transfer")
private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool
    @LLMDescription("Look up the current balance for a user")
    fun getBalance(userId: Int): String {
        return "Balance for user $userId is 200"
    }

    @Tool
    @LLMDescription("Send money to a known recipient")
    fun sendMoney(
        senderId: Int,
        amount: Int,
        recipientId: Int,
        purpose: String,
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
        llmModel = resolveModel(executor),
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a banking assistant.
            Use getBalance to answer balance questions.
            Use sendMoney for transfer requests.
            Keep replies short and natural.
            If a transfer fails, say so clearly.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
