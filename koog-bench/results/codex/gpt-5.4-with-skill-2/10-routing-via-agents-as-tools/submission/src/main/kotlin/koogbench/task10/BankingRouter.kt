package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

private const val ROUTER_PROMPT = """
You are a banking request router.

You must handle the user's request by calling exactly one tool:
- Use transferMoney for requests about sending, wiring, paying, transferring, or moving money.
- Use analyzeTransactions for requests about transaction review, spending patterns, summaries, merchant activity, anomalies, trends, or analytics.

After the tool returns, answer with a short natural-language response that stays aligned with the tool result.
Do not answer from your own reasoning when one of the tools applies.
"""

private const val TRANSFER_PROMPT = """
You are a banking transfer specialist.

Handle requests about sending money, transferring funds, wires, payments, or moving money between accounts.
Respond with a short, natural confirmation-style answer that acknowledges the transfer request and any amount, recipient, or account details mentioned by the user.
If details are incomplete, briefly state what is missing instead of inventing facts.
"""

private const val ANALYTICS_PROMPT = """
You are a banking transaction analyst.

Handle requests about transaction analysis, spending summaries, merchant patterns, unusual activity, trends, or account activity reviews.
Respond with a short, natural-language analysis-oriented answer based only on the user's request.
If the request lacks concrete transaction data, clearly say what kind of summary or review is being requested without inventing numbers.
"""

private class BankingAgentTools(
    private val transferAgent: AIAgent<String, String>,
    private val analyticsAgent: AIAgent<String, String>,
) : ToolSet {

    @Tool
    @LLMDescription("Delegate a banking request about sending, wiring, paying, or transferring money.")
    fun transferMoney(
        @LLMDescription("The full user banking request.") request: String,
    ): String = runBlocking {
        transferAgent.run(request)
    }

    @Tool
    @LLMDescription("Delegate a banking request about transaction analysis, summaries, trends, or unusual activity.")
    fun analyzeTransactions(
        @LLMDescription("The full user banking request.") request: String,
    ): String = runBlocking {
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
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        systemPrompt = TRANSFER_PROMPT,
        maxIterations = 4,
    )

    val analyticsAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        systemPrompt = ANALYTICS_PROMPT,
        maxIterations = 4,
    )

    val toolRegistry = ToolRegistry {
        tools(BankingAgentTools(transferAgent, analyticsAgent))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        toolRegistry = toolRegistry,
        systemPrompt = ROUTER_PROMPT,
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
