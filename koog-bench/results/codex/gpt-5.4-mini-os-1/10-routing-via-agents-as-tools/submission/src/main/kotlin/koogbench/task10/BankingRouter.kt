package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val ROUTER_PROMPT = """
    You are a banking request router.

    Never answer a request directly.
    If the user wants to send money, call the transferMoney tool.
    If the user wants transaction analysis, call the analyzeTransactions tool.
    Use exactly one tool per request, then provide a short natural-language summary of the tool result.
""".trimIndent()

private const val TRANSFER_PROMPT = """
    You are a money transfer specialist.

    Handle requests about sending money, moving funds, or making transfers.
    Produce a short, natural-language response that reflects the user's request.
""".trimIndent()

private const val ANALYTICS_PROMPT = """
    You are a transaction analytics specialist.

    Handle requests about analyzing transactions, spending patterns, balances, or suspicious activity.
    Produce a short, natural-language response that reflects the user's request.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferService = bankingService(
        executor = executor,
        promptId = "task10-transfer-money",
        systemPrompt = TRANSFER_PROMPT,
    )
    val analyticsService = bankingService(
        executor = executor,
        promptId = "task10-analyze-transactions",
        systemPrompt = ANALYTICS_PROMPT,
    )

    val toolRegistry = ToolRegistry {
        tool(
            transferService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Delegates money transfer requests to a specialized transfer agent.",
                inputDescription = "A single natural-language request about sending money or making a transfer.",
            )
        )
        tool(
            analyticsService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Delegates transaction analysis requests to a specialized analytics agent.",
                inputDescription = "A single natural-language request about analyzing transactions.",
            )
        )
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = ROUTER_PROMPT,
        temperature = 0.0,
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}

private fun bankingService(
    executor: PromptExecutor,
    promptId: String,
    systemPrompt: String,
): AIAgentService<String, String, GraphAIAgent<String, String>> {
    val agentConfig = AIAgentConfig(
        prompt = prompt(promptId) {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
    )
}
