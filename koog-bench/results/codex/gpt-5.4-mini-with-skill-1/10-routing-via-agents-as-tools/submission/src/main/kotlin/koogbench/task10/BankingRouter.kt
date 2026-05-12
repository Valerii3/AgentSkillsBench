package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.builtins.serializer

private val bankingModel = OpenAIModels.Chat.GPT4oMini

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = AIAgent(
        promptExecutor = executor,
        llmModel = bankingModel,
        strategy = singleRunStrategy(ToolCalls.SEQUENTIAL),
        systemPrompt = """
            You are a banking transfer specialist.
            Respond briefly and clearly to requests about sending money, bank transfers, or payments.
            Focus on the transfer details and return a short natural-language summary.
        """.trimIndent(),
        maxIterations = 4,
    )

    val analyticsAgent = AIAgent(
        promptExecutor = executor,
        llmModel = bankingModel,
        strategy = singleRunStrategy(ToolCalls.SEQUENTIAL),
        systemPrompt = """
            You are a transaction analytics specialist.
            Respond briefly and clearly to requests about transaction analysis, spending patterns, totals, trends, or anomalies.
            Focus on the requested analysis and return a short natural-language summary.
        """.trimIndent(),
        maxIterations = 4,
    )

    val toolRegistry = ToolRegistry {
        tool(
            createAgentTool(
                agent = transferAgent,
                name = "transferMoney",
                description = "Handle banking requests about sending money or making a transfer.",
            )
        )
        tool(
            createAgentTool(
                agent = analyticsAgent,
                name = "analyzeTransactions",
                description = "Handle banking requests about transaction analysis and spending insights.",
            )
        )
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = bankingModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You are a banking router.
            Classify each request as either money transfer or transaction analytics.
            If the request is about sending money, use the transferMoney tool.
            If the request is about analyzing transactions, use the analyzeTransactions tool.
            Do not answer directly before using the correct tool.
            After the tool returns, reply with a short natural-language response.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}

private fun createAgentTool(
    agent: AIAgent<String, String>,
    name: String,
    description: String,
): SimpleTool<String> =
    object : SimpleTool<String>(
        argsSerializer = String.serializer(),
        name = name,
        description = description,
    ) {
        override suspend fun execute(args: String): String = agent.run(args)
    }
