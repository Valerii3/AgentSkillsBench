package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private const val RouterSystemPrompt = """
    You are a banking router.
    Decide whether the request is about sending money or analyzing transactions.
    If it is about sending money, call transferMoney with the exact request.
    If it is about transaction analysis, call analyzeTransactions with the exact request.
    After the tool returns, respond with one short natural-language sentence.
""".trimIndent()

private const val TransferSystemPrompt = """
    You handle money transfer requests.
    Respond briefly and clearly, focusing on the transfer intent.
""".trimIndent()

private const val AnalyticsSystemPrompt = """
    You analyze bank transactions.
    Respond briefly with a concise analytical summary.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = OpenAIModels.Chat.GPT4oMini

    val transferService = AIAgentService(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = TransferSystemPrompt,
    )
    val transferMoneyTool = transferService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles natural-language requests for sending or transferring money.",
        inputDescription = "A single natural-language request about moving money.",
        inputType = typeToken<String>(),
    )

    val analyticsService = AIAgentService(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = AnalyticsSystemPrompt,
    )
    val analyzeTransactionsTool = analyticsService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles natural-language requests for analyzing transactions.",
        inputDescription = "A single natural-language request about transaction analysis.",
        inputType = typeToken<String>(),
    )

    val toolRegistry = ToolRegistry {
        tool(transferMoneyTool)
        tool(analyzeTransactionsTool)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        systemPrompt = RouterSystemPrompt,
        temperature = 0.0,
        maxIterations = 6,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
