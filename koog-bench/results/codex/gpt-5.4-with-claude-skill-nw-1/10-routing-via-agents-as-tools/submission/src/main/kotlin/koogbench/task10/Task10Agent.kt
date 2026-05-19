package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

private const val ROUTER_PROMPT = """
You are a banking router.

You must decide whether the user's request is about:
- sending, wiring, paying, transferring, or moving money
- analyzing, summarizing, categorizing, reviewing, or explaining transactions

Always use exactly one tool:
- `transferMoney` for transfer and payment requests
- `analyzeTransactions` for transaction analytics requests

Do not answer from general knowledge when a tool is available.
After the tool returns, respond with a short natural language answer.
"""

private const val TRANSFER_PROMPT = """
You are a banking transfer specialist.
Handle requests about sending money, moving funds, wiring money, or making payments.
Return one short natural language response that either:
- confirms the intended transfer in plain English, or
- clearly states the single most important missing transfer detail.
Do not mention tools or internal routing.
"""

private const val ANALYTICS_PROMPT = """
You are a banking transaction analyst.
Handle requests about transactions, spending patterns, summaries, categories, anomalies, or account activity.
Return one short natural language answer focused on the user's request.
Do not mention tools or internal routing.
"""

private class BankingSubAgentTools(
    private val transferAgent: AIAgent<String, String>,
    private val analyticsAgent: AIAgent<String, String>,
) : ToolSet {
    @Tool(customName = "transferMoney")
    fun transferMoney(request: String): String = runBlocking {
        transferAgent.run(request)
    }

    @Tool(customName = "analyzeTransactions")
    fun analyzeTransactions(request: String): String = runBlocking {
        analyticsAgent.run(request)
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TRANSFER_PROMPT,
        maxIterations = 4,
    )

    val analyticsAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ANALYTICS_PROMPT,
        maxIterations = 4,
    )

    val toolRegistry = ToolRegistry
        .builder()
        .tools(BankingSubAgentTools(transferAgent, analyticsAgent))
        .build()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ROUTER_PROMPT,
        toolRegistry = toolRegistry,
        maxIterations = 6,
    ) {
        @Suppress("UNCHECKED_CAST")
        (installExtraFeatures as AIAgent.FeatureContext.() -> Unit).invoke(this)
    }
}
