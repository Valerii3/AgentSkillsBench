package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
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

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = transfers.toList()
}

private const val DEFAULT_BALANCE = 200
private const val KNOWN_RECIPIENT_ID = 100
private const val KNOWN_RECIPIENT_NAME = "Alice Smith"

@LLMDescription(
    "Banking tools for checking the current user's balance and sending money. " +
        "If the user does not provide an id, assume userId=1 and senderId=1."
)
private class BankingToolSet(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool("getBalance")
    @LLMDescription(
        "Get the account balance for a user. " +
            "Use this when the user asks about their balance or available money."
    )
    fun getBalance(
        @LLMDescription("The numeric user id whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId is $DEFAULT_BALANCE."

    @Tool("sendMoney")
    @LLMDescription(
        "Send money from a sender to a known recipient. " +
            "The only valid recipient is Alice Smith with id 100 and phone +1 415 555 1234."
    )
    fun sendMoney(
        @LLMDescription("The numeric sender user id. Use 1 if the user does not specify it.")
        senderId: Int,
        @LLMDescription("The whole-number amount of money to send.")
        amount: Int,
        @LLMDescription("The numeric recipient id. Only recipient 100 is valid.")
        recipientId: Int,
        @LLMDescription("A short transfer purpose or memo.")
        purpose: String,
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
            )
        )

        return "Sent $amount to $KNOWN_RECIPIENT_NAME (id $recipientId) for \"$purpose\"."
    }
}

private fun createToolRegistry(transferLog: TransferLog): ToolRegistry = ToolRegistry {
    tools(BankingToolSet(transferLog).asTools())
}

private val agentStrategy = strategy<String, String>("money-transfer-agent") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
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
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
