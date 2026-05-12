package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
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

private const val KnownRecipientId = 100
private const val AvailableBalance = 200

@LLMDescription(
    "Banking tools. Use getBalance when the user asks about account balance. " +
        "Use sendMoney for transfers. Transfers are non-interactive and only recipient id 100 " +
        "is valid. Always provide senderId, amount, recipientId, and purpose when sending money."
)
private class BankingToolSet(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool("getBalance")
    @LLMDescription("Return the user's current balance. The response must include 200.")
    fun getBalance(
        @LLMDescription("Numeric user id whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is $AvailableBalance."

    @Tool("sendMoney")
    @LLMDescription(
        "Send money from a sender to a known recipient. " +
            "Only recipient id 100 is valid and belongs to Alice Smith."
    )
    fun sendMoney(
        @LLMDescription("Numeric id of the sender transferring funds.")
        senderId: Int,
        @LLMDescription("Whole-number amount to transfer.")
        amount: Int,
        @LLMDescription("Numeric recipient id. Only 100 is valid.")
        recipientId: Int,
        @LLMDescription("Short transfer purpose or payment memo.")
        purpose: String,
    ): String {
        if (recipientId != KnownRecipientId) {
            return "Invalid recipient: $recipientId"
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )

        return "Sent $amount to Alice Smith (recipient $recipientId) for \"$purpose\"."
    }
}

private fun createToolRegistry(transferLog: TransferLog): ToolRegistry =
    ToolRegistry {
        tools(BankingToolSet(transferLog).asTools())
    }

private val transferStrategy = strategy<String, String>("money-transfer") {
    val requestModel by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo requestModel)
    edge(requestModel forwardTo nodeFinish onAssistantMessage { true })
    edge(requestModel forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createToolRegistry(transferLog)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = transferStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
