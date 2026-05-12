package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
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
    private val entries = mutableListOf<SentTransfer>()

    @Synchronized
    fun record(t: SentTransfer) {
        entries += t
    }

    @Synchronized
    fun all(): List<SentTransfer> = entries.toList()
}

private object RecipientDirectory {
    const val aliceId: Int = 100

    fun isKnownRecipient(recipientId: Int): Boolean = recipientId == aliceId
}

@LLMDescription("Banking tools for checking a balance and sending money.")
private class BankingTools(
    private val transferLog: TransferLog,
) : ToolSet {

    @Tool
    @LLMDescription("Get the account balance for a user. The returned text includes the balance amount.")
    fun getBalance(
        @LLMDescription("Authenticated user's numeric ID. Use 1 when the user says 'my balance' and does not specify an ID.")
        userId: Int,
    ): String = "Balance for user $userId: 200"

    @Tool
    @LLMDescription(
        "Send money to a recipient. Valid recipient dataset: id 100 = Alice Smith, phone +1 415 555 1234. " +
            "For unknown recipients return an invalid-recipient result."
    )
    fun sendMoney(
        @LLMDescription("Sender's numeric user ID. Use 1 when the user refers to themselves and no explicit sender ID is given.")
        senderId: Int,
        @LLMDescription("Whole-number amount of money to send.")
        amount: Int,
        @LLMDescription("Recipient ID. Use 100 for Alice Smith. Unknown IDs must be rejected.")
        recipientId: Int,
        @LLMDescription("Short transfer purpose such as rent, dinner, or gift.")
        purpose: String,
    ): String {
        if (!RecipientDirectory.isKnownRecipient(recipientId)) {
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

        return "Successfully sent $amount from user $senderId to recipient $recipientId for $purpose."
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

    val config = AIAgentConfig(
        prompt = prompt("money-transfer-agent") {
            system(
                """
                You are a concise banking assistant.
                Handle only two actions with tools:
                - getBalance(userId: Int)
                - sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String)

                Rules:
                - Always use a banking tool before answering.
                - For "my balance" with no explicit user ID, use userId 1.
                - For transfers from the user with no explicit sender ID, use senderId 1.
                - Known recipient dataset:
                  - id 100 = Alice Smith, phone +1 415 555 1234
                - If the user refers to Alice Smith or that phone number, use recipientId 100.
                - Unknown recipient IDs such as 999 must go to sendMoney and the tool result will say Invalid recipient.
                - Return a short natural-language answer that states the balance or the transfer result.
                - Do not ask follow-up questions or request confirmation.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
