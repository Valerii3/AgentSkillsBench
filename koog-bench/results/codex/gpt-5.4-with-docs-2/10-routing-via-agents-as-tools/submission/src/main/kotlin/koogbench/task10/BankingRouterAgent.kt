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

private val MODEL = OpenAIModels.Chat.GPT4oMini

private val transferPrompt = """
    You are a banking money-transfer specialist.
    The user request you receive is already classified as a money movement request.
    Respond in short natural language.
    Confirm the intended transfer when the request is clear.
    If key details are missing, briefly say what is missing instead of inventing facts.
""".trimIndent()

private val analyticsPrompt = """
    You are a banking transaction-analytics specialist.
    The user request you receive is already classified as a transaction analysis request.
    Respond in short natural language.
    Summarize the requested analysis clearly and do not invent unavailable transaction data.
    If the request lacks enough detail, briefly state what is needed.
""".trimIndent()

private val routerPrompt = """
    You are a banking router.
    You must handle every request by calling exactly one tool before you answer.
    Never answer directly without using a tool.
    
    Choose `transferMoney` for requests about:
    - sending money
    - transferring funds
    - paying someone
    - wiring or moving money to another person or account
    
    Choose `analyzeTransactions` for requests about:
    - transaction history
    - spending analysis
    - summaries, trends, categories, merchants, anomalies, or insights
    
    Pass the user's request through unchanged to the selected tool.
    After the tool returns, reply with a short natural-language answer based on the tool result.
    Call only one tool.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val emptyTools = ToolRegistry {}

    val transferService = AIAgentService(
        executor = executor,
        llmModel = MODEL,
        systemPrompt = transferPrompt,
        toolRegistry = emptyTools,
    )

    val analyticsService = AIAgentService(
        executor = executor,
        llmModel = MODEL,
        systemPrompt = analyticsPrompt,
        toolRegistry = emptyTools,
    )

    val transferTool = transferService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles banking money transfer requests and returns a short transfer response.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's money transfer request.",
            type = ToolParameterType.String,
        ),
    )

    val analyticsTool = analyticsService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles banking transaction analysis requests and returns a short analytics response.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's transaction analysis request.",
            type = ToolParameterType.String,
        ),
    )

    return AIAgent(
        executor = executor,
        llmModel = MODEL,
        systemPrompt = routerPrompt,
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
