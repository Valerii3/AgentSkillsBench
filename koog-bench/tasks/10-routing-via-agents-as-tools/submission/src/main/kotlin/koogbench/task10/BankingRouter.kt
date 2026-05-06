package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val ROUTER_SYSTEM_PROMPT = """
    You are a banking router.
    Decide whether the user request is about sending money or analyzing transactions.
    If the request is about transferring money, call the `transferMoney` tool.
    If the request is about transaction analysis, patterns, balances, totals, or summaries, call the `analyzeTransactions` tool.
    Never answer directly before using the appropriate tool.
    After the tool returns, respond with one short natural language sentence.
"""

private const val TRANSFER_SYSTEM_PROMPT = """
    You handle money transfer requests.
    Respond briefly and naturally to the request you receive.
"""

private const val ANALYTICS_SYSTEM_PROMPT = """
    You handle transaction analytics requests.
    Respond briefly and naturally to the request you receive.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TRANSFER_SYSTEM_PROMPT.trimIndent(),
        toolRegistry = ToolRegistry { },
    )

    val analyticsService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ANALYTICS_SYSTEM_PROMPT.trimIndent(),
        toolRegistry = ToolRegistry { },
    )

    val transferTool = transferService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles requests about sending money or transferring funds.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "A single banking transfer request.",
            type = ToolParameterType.String,
        ),
    )

    val analyticsTool = analyticsService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles requests about transaction analytics and summaries.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "A single transaction analytics request.",
            type = ToolParameterType.String,
        ),
    )

    return AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ROUTER_SYSTEM_PROMPT.trimIndent(),
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
    ) {
        installExtraFeatures()
    }
}
