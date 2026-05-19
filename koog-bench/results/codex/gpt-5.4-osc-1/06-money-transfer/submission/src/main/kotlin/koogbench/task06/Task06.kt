package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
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

    @Synchronized
    fun record(t: SentTransfer) {
        transfers += t
    }

    @Synchronized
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
    ),
)

@LLMDescription("Banking tools for checking balance and sending money.")
class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {
    @Tool
    @LLMDescription("Get the balance for a user account.")
    fun getBalance(
        @LLMDescription("The user ID whose balance should be checked.")
        userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool
    @LLMDescription("Send money from one user to a known recipient.")
    fun sendMoney(
        @LLMDescription("The sender's user ID.")
        senderId: Int,
        @LLMDescription("The amount of money to send as a whole-number amount.")
        amount: Int,
        @LLMDescription("The recipient ID.")
        recipientId: Int,
        @LLMDescription("The transfer purpose or memo.")
        purpose: String,
    ): String {
        val recipient = knownRecipients.firstOrNull { it.id == recipientId }
            ?: return "Invalid recipient"

        val transfer = SentTransfer(
            senderId = senderId,
            amount = amount,
            recipientId = recipientId,
            purpose = purpose,
        )
        transferLog.record(transfer)
        return "Transfer sent: $amount to ${recipient.name} ${recipient.surname} (id $recipientId) for $purpose."
    }
}

private fun systemPrompt(): String = """
    You are a banking assistant.
    Always use the available banking tools for balance and transfer requests.
    Do not invent balances or transfer outcomes without calling a tool first.
    Keep the final answer short and natural.
    
    Known recipient dataset:
    - id 100: Alice Smith, phone +1 415 555 1234
    
    Argument rules:
    - If the user asks for "my balance" and gives no user ID, use userId 1.
    - If the user asks to transfer money and gives no sender ID, use senderId 1.
    - If the user names Alice Smith or Alice without an ID, use recipientId 100.
    - If the user gives a recipient ID explicitly, pass that ID to the transfer tool.
    - If the purpose is omitted, use "transfer".
    
    After tool results, answer with a brief confirmation or error message only.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(BankingTools(transferLog))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task06-money-transfer") {
            system(systemPrompt())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
