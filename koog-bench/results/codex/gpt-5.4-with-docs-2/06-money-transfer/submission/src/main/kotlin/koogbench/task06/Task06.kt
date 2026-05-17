package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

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

private val knownRecipients = listOf(
    Recipient(
        id = 100,
        name = "Alice",
        surname = "Smith",
        phone = "+1 415 555 1234",
    )
)

@LLMDescription("Banking tools for checking a user's balance and sending a transfer.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool(customName = "getBalance")
    @LLMDescription("Gets the balance for the given banking user. Always use userId 123 for this task.")
    fun getBalance(
        @LLMDescription("The banking user id.") userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool(customName = "sendMoney")
    @LLMDescription(
        "Sends money from senderId to recipientId for the given purpose. " +
            "Use senderId 123. If the recipientId is unknown, this returns Invalid recipient."
    )
    fun sendMoney(
        @LLMDescription("The sender user id.") senderId: Int,
        @LLMDescription("The transfer amount as a whole-number integer.") amount: Int,
        @LLMDescription("The recipient id. Alice Smith is recipientId 100.") recipientId: Int,
        @LLMDescription("A short transfer purpose.") purpose: String,
    ): String {
        val recipient = knownRecipients.firstOrNull { it.id == recipientId } ?: return "Invalid recipient"
        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )
        return "Sent $amount to ${recipient.name} ${recipient.surname} for $purpose"
    }
}

private const val SYSTEM_PROMPT = """
You are a banking assistant for a single user with userId 123.

Use tools to fulfill requests:
- For any balance question, call getBalance with userId 123.
- For any transfer request, call sendMoney exactly once when you have enough information.
- The only known recipient in the banking dataset is Alice Smith with recipientId 100 and phone +1 415 555 1234.
- If the user gives an explicit numeric recipient id, pass that id to sendMoney even if it might be invalid.
- If the user asks to transfer money to any recipient other than Alice Smith and gives no recipient id, use recipientId 999 so the tool can validate and reject it.
- Always use senderId 123.
- Do not ask the user for confirmation.
- Keep the final answer short and based on the tool result.
"""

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
        systemPrompt = SYSTEM_PROMPT,
        toolRegistry = toolRegistry,
        strategy = chatAgentStrategy(),
        temperature = 0.0,
    ) {
        installExtraFeatures()
    }
}
