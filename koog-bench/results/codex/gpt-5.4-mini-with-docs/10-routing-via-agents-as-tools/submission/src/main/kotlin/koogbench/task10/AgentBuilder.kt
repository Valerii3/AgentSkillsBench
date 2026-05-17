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

private const val ROUTER_PROMPT = """
    You are a banking router.
    Decide whether the user's request is about sending money or analyzing transactions.
    If the request is about money transfer, call the transferMoney tool.
    If the request is about transaction analytics, call the analyzeTransactions tool.
    After the tool returns, give a short natural-language answer.
    Keep the response concise.
""".trimIndent()

private const val TRANSFER_PROMPT = """
    You are a specialist banking assistant for money transfers.
    Handle only money transfer requests.
    Respond concisely and focus on the transfer task.
""".trimIndent()

private const val ANALYTICS_PROMPT = """
    You are a specialist banking assistant for transaction analytics.
    Handle only transaction analysis requests.
    Respond concisely and focus on the analytics task.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TRANSFER_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {}
    )

    val analyticsService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ANALYTICS_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {}
    )

    val transferMoneyTool = transferService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Transfers money by handling a single natural-language request.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "A natural-language money transfer request.",
            type = ToolParameterType.String,
        ),
    )

    val analyzeTransactionsTool = analyticsService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Analyzes transactions by handling a single natural-language request.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "A natural-language transaction analytics request.",
            type = ToolParameterType.String,
        ),
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ROUTER_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(transferMoneyTool)
            tool(analyzeTransactionsTool)
        }
    ) {
        installExtraFeatures()
    }
}
