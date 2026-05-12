package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private const val ROUTER_SYSTEM_PROMPT = """
    You are a banking router.
    If the user wants to send, move, transfer, or wire money, call transferMoney.
    If the user wants to inspect, analyze, summarize, categorize, or review transactions, call analyzeTransactions.
    After the sub-agent responds, give the user a short natural language answer.
""".trimIndent()

private const val TRANSFER_SYSTEM_PROMPT = """
    You handle money transfers.
    Respond briefly and focus on the transfer request.
""".trimIndent()

private const val ANALYTICS_SYSTEM_PROMPT = """
    You analyze transaction activity.
    Respond briefly with the most useful banking insight.
""".trimIndent()

private fun createTransferTool(executor: PromptExecutor) =
    AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = TRANSFER_SYSTEM_PROMPT,
    ).createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles requests to send or transfer money.",
        inputDescription = "A single natural language request about sending money.",
        inputType = typeToken<String>(),
    )

private fun createAnalyticsTool(executor: PromptExecutor) =
    AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = ANALYTICS_SYSTEM_PROMPT,
    ).createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles requests to analyze transactions.",
        inputDescription = "A single natural language request about transaction analysis.",
        inputType = typeToken<String>(),
    )

private fun createToolRegistry(executor: PromptExecutor): ToolRegistry =
    ToolRegistry {
        tool(createTransferTool(executor))
        tool(createAnalyticsTool(executor))
    }

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = ROUTER_SYSTEM_PROMPT,
        temperature = 0.0,
        maxIterations = 6,
        toolRegistry = createToolRegistry(executor),
    ) {
        installExtraFeatures()
    }
