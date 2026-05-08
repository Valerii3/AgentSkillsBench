package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.dsl.graph.agent
import ai.koog.agents.dsl.tools.toolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a payment status assistant. When a user asks about a transaction status,
        identify the transaction ID and use the payment_status tool to look it up.
        Provide a natural language response with the payment status.
    """.trimIndent()

    val paymentData = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending"
    )

    val config = AIAgentConfig(
        prompt = prompt("payment-agent") { system(systemPrompt) },
        model = executor.model,
        maxAgentIterations = 10,
    )

    val toolRegistry = toolRegistry {
        tool("payment_status") { transactionId: String ->
            paymentData[transactionId] ?: "Cannot find"
        }
    }

    return agent(config) {
        tools(toolRegistry)
        features(installExtraFeatures)
    }
}
