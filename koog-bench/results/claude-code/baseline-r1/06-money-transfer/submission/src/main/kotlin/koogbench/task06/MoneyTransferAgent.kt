package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers.add(t)
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val recipients = mapOf(100 to "Alice Smith")

    val systemPrompt = """
        You are a helpful banking assistant. You have access to tools:
        - getBalance: Check account balance. Takes userId (Int).
        - sendMoney: Send money to a recipient. Takes senderId, amount, recipientId (all Int), and purpose (String).

        When a user asks about their balance, call getBalance.
        When a user wants to transfer money, call sendMoney.
        Respond naturally based on the tool results.
    """.trimIndent()

    val agent = GraphAIAgent.builder()
        .executor(executor)
        .prompt(prompt { system(systemPrompt) })
        .tool("getBalance") { userId: Int ->
            "Your balance for user $userId is \$200"
        }
        .tool("sendMoney") { senderId: Int, amount: Int, recipientId: Int, purpose: String ->
            if (recipientId !in recipients) {
                "Invalid recipient"
            } else {
                transferLog.record(
                    SentTransfer(
                        senderId = senderId,
                        amount = amount,
                        recipientId = recipientId,
                        purpose = purpose
                    )
                )
                "Successfully transferred \$$amount to ${recipients[recipientId]} for $purpose"
            }
        }
        .build() as GraphAIAgent

    agent.installFeatures(installExtraFeatures)

    return agent
}
