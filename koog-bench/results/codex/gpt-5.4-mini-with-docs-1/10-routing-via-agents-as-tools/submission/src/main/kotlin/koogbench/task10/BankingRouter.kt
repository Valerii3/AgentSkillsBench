package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private const val ROUTER_SYSTEM_PROMPT = """
    You are a banking router.
    Decide whether the user request is about sending money or analyzing transactions.
    If it is about sending money, call transferMoney.
    If it is about transaction analytics, call analyzeTransactions.
    Use exactly one tool and do not answer directly before using the correct tool.
    After the tool returns, respond with a short natural language answer.
""".trimIndent()

private const val TRANSFER_SYSTEM_PROMPT = """
    You are a transfer specialist for banking requests.
    Respond briefly and naturally to requests about sending money.
    Keep the reply concise and focus on the transfer action.
""".trimIndent()

private const val ANALYTICS_SYSTEM_PROMPT = """
    You are a transaction analytics specialist for banking requests.
    Respond briefly and naturally to requests about transaction analysis.
    Keep the reply concise and focus on the analysis result.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        executor = executor,
        systemPrompt = TRANSFER_SYSTEM_PROMPT,
        toolRegistry = ToolRegistry {},
    )

    val analyticsAgentService = AIAgentService(
        executor = executor,
        systemPrompt = ANALYTICS_SYSTEM_PROMPT,
        toolRegistry = ToolRegistry {},
    )

    val toolRegistry = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Handles money transfer requests.",
                inputDescription = "A single natural language transfer request.",
                inputType = typeToken<String>(),
            )
        )
        tool(
            analyticsAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Handles transaction analysis requests.",
                inputDescription = "A single natural language transaction analytics request.",
                inputType = typeToken<String>(),
            )
        )
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = ROUTER_SYSTEM_PROMPT,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
