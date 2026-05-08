package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tool.Tool
import ai.koog.agents.core.tool.ToolRegistry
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

private val recipients = mapOf(
    100 to Recipient("Alice", "Smith", "+1 415 555 1234")
)

private data class Recipient(val name: String, val surname: String, val phone: String)

private class GetBalanceTool : Tool {
    override val name: String = "getBalance"
    override val description: String = "Get the account balance for a user"
    override val parameters: Map<String, Any> = mapOf(
        "userId" to mapOf(
            "type" to "integer",
            "description" to "The user ID"
        )
    )

    override fun execute(args: Map<String, Any>): String {
        val userId = (args["userId"] as? Number)?.toInt()
        return if (userId != null) {
            "The balance for user $userId is 200"
        } else {
            "Invalid user ID"
        }
    }
}

private class SendMoneyTool(private val transferLog: TransferLog) : Tool {
    override val name: String = "sendMoney"
    override val description: String = "Send money to a recipient"
    override val parameters: Map<String, Any> = mapOf(
        "senderId" to mapOf("type" to "integer", "description" to "The sender's user ID"),
        "amount" to mapOf("type" to "integer", "description" to "The amount to send"),
        "recipientId" to mapOf("type" to "integer", "description" to "The recipient's user ID"),
        "purpose" to mapOf("type" to "string", "description" to "The purpose of the transfer")
    )

    override fun execute(args: Map<String, Any>): String {
        val senderId = (args["senderId"] as? Number)?.toInt()
        val amount = (args["amount"] as? Number)?.toInt()
        val recipientId = (args["recipientId"] as? Number)?.toInt()
        val purpose = args["purpose"] as? String

        if (senderId == null || amount == null || recipientId == null || purpose == null) {
            return "Invalid parameters"
        }

        if (recipientId !in recipients) {
            return "Invalid recipient"
        }

        transferLog.record(SentTransfer(senderId, amount, recipientId, purpose))
        val recipient = recipients[recipientId]!!
        return "Successfully sent $amount to ${recipient.name} ${recipient.surname} for $purpose"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry().apply {
        register(GetBalanceTool())
        register(SendMoneyTool(transferLog))
    }

    val config = AIAgentConfig(
        prompt = prompt("banking-agent") {
            system("""
                You are a helpful banking assistant. Help users by:
                1. Checking their account balance when asked
                2. Sending money to known recipients

                Use the available tools to complete these tasks.
                Provide clear, concise responses about the results.
            """.trimIndent())
        },
        model = executor.model,
        maxAgentIterations = 20
    )

    return GraphAIAgent.build(config, toolRegistry) {
        installExtraFeatures()
    }
}
