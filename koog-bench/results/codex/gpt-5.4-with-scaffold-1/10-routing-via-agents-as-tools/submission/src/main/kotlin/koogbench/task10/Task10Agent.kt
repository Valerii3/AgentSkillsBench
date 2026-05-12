package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.asTool
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.Tool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.AIAgentStrategies
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import kotlinx.serialization.builtins.serializer

private val defaultModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "banking-router-model",
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildSpecializedAgent(
        executor = executor,
        name = "banking-transfer-agent",
        systemPrompt = """
            You are a banking money transfer specialist.
            Handle requests about sending, transferring, wiring, or paying money.
            Extract the key details from the user's request, such as sender intent,
            recipient, amount, currency, source account, destination account, and timing.
            If a detail is missing, acknowledge that briefly instead of inventing it.
            Respond in 1-2 short sentences as if the transfer request has been routed correctly.
        """.trimIndent(),
    )

    val analyticsAgent = buildSpecializedAgent(
        executor = executor,
        name = "banking-analytics-agent",
        systemPrompt = """
            You are a banking transaction analytics specialist.
            Handle requests about transaction history, spending patterns, merchant activity,
            balances, summaries, trends, anomalies, or suspicious transactions.
            Summarize the analysis request clearly and mention the main focus of the analysis.
            If the request lacks data or time range, note that briefly instead of inventing numbers.
            Respond in 1-2 short sentences.
        """.trimIndent(),
    )

    val toolRegistry = ToolRegistry.builder()
        .tool(
            createAgentTool(
                agent = transferAgent,
                name = "transferMoney",
                description = "Route a natural language banking request about sending or transferring money.",
            )
        )
        .tool(
            createAgentTool(
                agent = analyticsAgent,
                name = "analyzeTransactions",
                description = "Route a natural language banking request about transaction analysis or spending insights.",
            )
        )
        .build()

    val routerConfig = AIAgentConfig.withSystemPrompt(
        """
            You are a banking request router.
            Your only job is to choose the correct tool for the user's request and then reply naturally.

            Tool selection rules:
            - Use transferMoney for sending money, wiring funds, making payments, or moving money between accounts.
            - Use analyzeTransactions for transaction review, spending analysis, merchant/category summaries, trends, balances, or suspicious activity review.

            You must call exactly one tool before giving your final answer.
            Do not answer directly without using a tool.
            After the tool returns, provide a short natural language response grounded in the tool result.
        """.trimIndent(),
        defaultModel,
    )

    return AIAgent(
        executor,
        routerConfig,
        AIAgentStrategies.chatAgentStrategy(),
        toolRegistry,
        "banking-router-agent",
        installExtraFeatures,
    )
}

private fun buildSpecializedAgent(
    executor: PromptExecutor,
    name: String,
    systemPrompt: String,
): AIAgent<String, String> {
    val config = AIAgentConfig.withSystemPrompt(systemPrompt, defaultModel)

    return AIAgent(
        executor,
        config,
        AIAgentStrategies.chatAgentStrategy(),
        ToolRegistry(),
        name,
        {},
    )
}

private fun createAgentTool(
    agent: AIAgent<String, String>,
    name: String,
    description: String,
): Tool<*, *> = agent.asTool(
    name,
    description,
    "A single natural language banking request.",
    String.serializer(),
    String.serializer(),
)
