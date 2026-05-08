package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.config.withSystemPrompt
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

private const val ROUTER_PROMPT = """
    You are a banking router.
    Decide whether the user request is about sending money or analyzing transactions.
    Use exactly one matching tool:
    - transferMoney for money transfer requests
    - analyzeTransactions for transaction analysis requests
    After the tool returns, respond with a short natural language confirmation.
    If the request is unclear, choose the closest match and keep the response brief.
""".trimIndent()

private const val TRANSFER_PROMPT = """
    You are a transfer money specialist.
    Interpret the user's request about sending money and answer briefly with the transfer details or next step.
""".trimIndent()

private const val ANALYTICS_PROMPT = """
    You are a transaction analytics specialist.
    Interpret the user's request about analyzing transactions and answer briefly with the analysis summary or next step.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = OpenAIModels.Chat.GPT4o

    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = AIAgentConfig.withSystemPrompt(
            prompt = TRANSFER_PROMPT,
            llm = model,
            maxAgentIterations = 2,
        ),
        strategy = singleRunStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        installFeatures = {},
    )

    val analyticsAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = AIAgentConfig.withSystemPrompt(
            prompt = ANALYTICS_PROMPT,
            llm = model,
            maxAgentIterations = 2,
        ),
        strategy = singleRunStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        installFeatures = {},
    )

    val transferMoneyTool = transferAgentService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles banking requests about sending money or transferring funds.",
        inputDescription = "A natural language transfer request.",
    )

    val analyzeTransactionsTool = analyticsAgentService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles banking requests about analyzing transactions.",
        inputDescription = "A natural language transaction analysis request.",
    )

    val routerTools = ToolRegistry {
        tool(transferMoneyTool)
        tool(analyzeTransactionsTool)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = singleRunStrategy(),
        toolRegistry = routerTools,
        systemPrompt = ROUTER_PROMPT,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
