package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val routerModel = OpenAIModels.Chat.GPT4oMini

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferService = AIAgentService(
        promptExecutor = executor,
        llmModel = routerModel,
        systemPrompt = """
            You are a banking transfer specialist.
            Handle requests about sending money, moving funds, wiring money, or paying someone.
            Reply in natural language with a short transfer-oriented answer.
            If the request is missing concrete transfer details, say what is still needed.
            Do not analyze spending trends or categorize transactions unless it directly supports a transfer request.
        """.trimIndent(),
        maxIterations = 6,
    )

    val analyticsService = AIAgentService(
        promptExecutor = executor,
        llmModel = routerModel,
        systemPrompt = """
            You are a banking analytics specialist.
            Handle requests about transactions, spending patterns, summaries, trends, unusual activity, or budgeting insights.
            Reply in natural language with a short analysis-oriented answer.
            Do not help move money unless the user is explicitly asking for a transfer.
        """.trimIndent(),
        maxIterations = 6,
    )

    val transferTool = transferService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handle money transfer requests such as sending money, wiring funds, or paying someone.",
        inputDescription = "A natural language money transfer request.",
    )

    val analyticsTool = analyticsService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Analyze banking transactions, spending patterns, summaries, trends, and unusual activity.",
        inputDescription = "A natural language transaction analysis request.",
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = routerModel,
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
        systemPrompt = """
            You are a banking request router.
            You must respond by calling exactly one tool before giving the final answer.
            Choose `transferMoney` for requests about sending money, paying someone, wiring funds, or moving money.
            Choose `analyzeTransactions` for requests about transaction history, summaries, categorization, trends, suspicious activity, or spending analysis.
            Never answer directly without using one of those tools first.
            After the tool returns, provide a short natural language response based on the tool result.
        """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
