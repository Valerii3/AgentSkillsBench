package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.config.withSystemPrompt
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.tool
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.time.Clock

private const val ROUTER_PROMPT = """
You are a banking router.
If the request is about sending money, payments, or transfers, call transferMoney.
If the request is about transaction analysis, spending patterns, anomalies, or transaction history, call analyzeTransactions.
Call exactly one matching tool, then answer briefly and naturally using the tool result.
"""

private const val TRANSFER_PROMPT = """
You are a transfer-money specialist.
Handle requests about sending money, moving funds, and payment transfers.
Return a short natural language response that confirms the transfer request and summarizes the important details.
"""

private const val ANALYTICS_PROMPT = """
You are a transaction-analysis specialist.
Handle requests about transaction histories, spending patterns, anomalies, categorization, and account activity.
Return a short natural language response that summarizes the analysis clearly and concisely.
"""

private fun createAgentConfig(
    systemPrompt: String,
    agentId: String,
    maxAgentIterations: Int,
): AIAgentConfig =
    AIAgentConfig.withSystemPrompt(
        prompt = systemPrompt,
        id = agentId,
        maxAgentIterations = maxAgentIterations,
    )

private fun buildAgentTool(
    executor: PromptExecutor,
    agentId: String,
    toolName: String,
    toolDescription: String,
    systemPrompt: String,
    inputDescription: String,
) = AIAgentService(
    promptExecutor = executor,
    agentConfig = createAgentConfig(
        systemPrompt = systemPrompt,
        agentId = agentId,
        maxAgentIterations = 4,
    ),
    strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
).createAgentTool(
    agentName = toolName,
    agentDescription = toolDescription,
    inputDescription = inputDescription,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTool = buildAgentTool(
        executor = executor,
        agentId = "task10-transfer-agent",
        toolName = "transferMoney",
        toolDescription = "Routes a transfer request to a specialized money-transfer agent.",
        systemPrompt = TRANSFER_PROMPT,
        inputDescription = "A natural language request to send money or make a payment transfer.",
    )

    val analyticsTool = buildAgentTool(
        executor = executor,
        agentId = "task10-analytics-agent",
        toolName = "analyzeTransactions",
        toolDescription = "Routes a transaction-analysis request to a specialized analytics agent.",
        systemPrompt = ANALYTICS_PROMPT,
        inputDescription = "A natural language request to analyze transactions or account activity.",
    )

    val toolRegistry = ToolRegistry {
        tool(transferTool)
        tool(analyticsTool)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        agentConfig = createAgentConfig(
            systemPrompt = ROUTER_PROMPT,
            agentId = "task10-router-agent",
            maxAgentIterations = 6,
        ),
        toolRegistry = toolRegistry,
        id = "task10-router-agent",
        clock = Clock.System,
        installFeatures = installExtraFeatures,
    )
}
