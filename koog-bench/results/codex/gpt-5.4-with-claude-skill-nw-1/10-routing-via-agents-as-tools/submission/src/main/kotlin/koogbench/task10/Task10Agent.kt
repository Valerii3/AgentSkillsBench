package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.params.LLMParams

private const val ROUTER_PROMPT = """
You are a banking request router.

Your job is to decide whether the user's request is about:
1. sending or moving money, or
2. analyzing transactions, spending, or account activity.

You have exactly two tools:
- transferMoney: use for requests to send, transfer, wire, pay, or move money.
- analyzeTransactions: use for requests to review, summarize, analyze, categorize, or explain transactions.

Rules:
- Always call exactly one tool before producing the final answer.
- Do not answer from your own knowledge when one of these tools can handle the request.
- If the request is ambiguous, choose the best matching tool.
- Keep the final answer short, natural, and banking-focused.
"""

private const val TRANSFER_PROMPT = """
You are a banking money transfer specialist.

Handle requests about sending, transferring, wiring, or moving money.
Respond briefly and naturally.
If the request is missing details such as amount, source account, or recipient, say what is missing in a concise way.
Do not perform analytics or transaction review.
"""

private const val ANALYTICS_PROMPT = """
You are a banking transaction analytics specialist.

Handle requests about transaction history, spending analysis, unusual activity, categorization, trends, or summaries.
Respond briefly and naturally.
If the request lacks transaction details, state what information would help, but still provide the best concise analysis-oriented response you can.
Do not handle money transfers.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig("task10-transfer", TRANSFER_PROMPT, maxIterations = 4),
    )
    val analyticsService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig("task10-analytics", ANALYTICS_PROMPT, maxIterations = 4),
    )

    val toolRegistry = ToolRegistry {
        tool(
            transferService.createAgentTool<String, String>(
                agentName = "transferMoney",
                agentDescription = "Handles requests to send, wire, pay, or move money.",
                inputDescription = "The user's money transfer request.",
            )
        )
        tool(
            analyticsService.createAgentTool<String, String>(
                agentName = "analyzeTransactions",
                agentDescription = "Handles requests to analyze transactions or spending activity.",
                inputDescription = "The user's transaction analytics request.",
            )
        )
    }

    val routerService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig("task10-router", ROUTER_PROMPT, maxIterations = 6),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )

    return routerService.createAgent()
}

private fun agentConfig(id: String, systemPrompt: String, maxIterations: Int): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt(
            id = id,
            params = LLMParams(
                temperature = 0.1,
                toolChoice = LLMParams.ToolChoice.Auto,
            ),
        ) {
            system(systemPrompt.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = maxIterations,
    )
