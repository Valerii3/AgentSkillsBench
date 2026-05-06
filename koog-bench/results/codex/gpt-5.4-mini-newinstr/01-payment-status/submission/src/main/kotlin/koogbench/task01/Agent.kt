package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentSimpleStrategies
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private object PaymentStatusTools {
    private val statuses = mapOf(
        "T1001" to "Paid",
        "T1002" to "Unpaid",
        "T1003" to "Paid",
        "T1004" to "Paid",
        "T1005" to "Pending",
    )

    @Suppress("unused")
    fun paymentStatus(transactionId: String): String = statuses[transactionId] ?: "Cannot find"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = executor.models().firstOrNull() ?: OpenAIModels.Chat.GPT4oMini
    val tools = ToolRegistry.builder()
        .tool(
            PaymentStatusTools::paymentStatus,
            PaymentStatusTools,
            "payment_status",
            "Look up the payment status for a transactionId.",
        )
        .build()

    return AIAgent.builder()
        .promptExecutor(executor)
        .llmModel(model)
        .toolRegistry(tools)
        .systemPrompt(
            "You answer questions about payment status. " +
                "Extract the transaction ID from the user message, call the payment_status tool, " +
                "and reply naturally with the status. If the tool returns Cannot find, reply with Cannot find.",
        )
        .maxIterations(4)
        .graphStrategy(AIAgentSimpleStrategies.singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL))
        .install(installExtraFeatures)
        .build()
}
