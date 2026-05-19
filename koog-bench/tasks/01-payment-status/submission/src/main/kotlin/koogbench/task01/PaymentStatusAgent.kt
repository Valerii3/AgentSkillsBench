package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.tool.SimpleTool
import ai.koog.prompt.executor.model.PromptExecutor

private val PAYMENT_DATA = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending"
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(SimpleTool(
            name = "payment_status",
            description = "Look up the payment status for a transaction ID",
            parameters = mapOf("transactionId" to "string"),
            handler = { params ->
                val transactionId = params["transactionId"] as? String ?: ""
                val status = PAYMENT_DATA[transactionId] ?: "Cannot find"
                status
            }
        ))
    }

    val agent = GraphAIAgent<String, String>(
        promptExecutor = executor,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures
    )

    return agent
}
