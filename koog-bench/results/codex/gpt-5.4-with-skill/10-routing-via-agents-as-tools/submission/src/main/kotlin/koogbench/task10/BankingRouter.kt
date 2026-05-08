package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

private val benchModel = OpenAIModels.Chat.GPT4oMini

private const val TRANSFER_PROMPT = """
You are a banking transfer specialist.
The request you receive is already a money-movement request.
Reply with one short natural-language sentence that confirms the transfer intent.
Keep the answer concise and action-oriented.
"""

private const val ANALYTICS_PROMPT = """
You are a banking transaction analyst.
The request you receive is already about transaction history, spending, summaries, trends, or anomalies.
Reply with one short natural-language sentence that provides an analytics-style answer.
Keep the answer concise and insight-focused.
"""

private const val ROUTER_PROMPT = """
You are a banking router.

Every user request belongs to exactly one category:
- Money transfer: send, transfer, pay, wire, move, or deposit money to a person or account.
- Transaction analytics: analyze transactions, spending summaries, categories, trends, balances, recent activity, or anomalies.

You must call exactly one tool before answering.
Use transferMoney for money movement requests.
Use analyzeTransactions for analytics or transaction-history requests.
Pass the full original user request string into the chosen tool.
Never answer directly without calling one tool first.

Examples:
- "Send 40 dollars to Alice" -> transferMoney
- "Move 200 from checking to savings" -> transferMoney
- "Analyze my recent coffee spending" -> analyzeTransactions
- "What patterns do you see in these transactions?" -> analyzeTransactions

After the tool returns, provide a short natural-language response based on the tool result.
"""

private fun buildTransferAgent(executor: PromptExecutor): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = benchModel,
        systemPrompt = TRANSFER_PROMPT.trimIndent(),
        maxIterations = 4,
    )

private fun buildAnalyticsAgent(executor: PromptExecutor): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = benchModel,
        systemPrompt = ANALYTICS_PROMPT.trimIndent(),
        maxIterations = 4,
    )

@LLMDescription("Banking tools backed by specialist sub-agents.")
class BankingSubAgentTools(
    private val transferAgent: AIAgent<String, String>,
    private val analyticsAgent: AIAgent<String, String>,
) : ToolSet {

    @Tool
    @LLMDescription(
        "Delegate money movement requests to the transfer specialist. " +
            "Use this for send, transfer, pay, wire, or move-money requests. " +
            "Pass the full original user request string.",
    )
    fun transferMoney(
        @LLMDescription("The full original user request.") request: String,
    ): String = runBlocking { transferAgent.run(request) }

    @Tool
    @LLMDescription(
        "Delegate transaction analysis requests to the analytics specialist. " +
            "Use this for spending summaries, transaction review, categories, trends, or anomalies. " +
            "Pass the full original user request string.",
    )
    fun analyzeTransactions(
        @LLMDescription("The full original user request.") request: String,
    ): String = runBlocking { analyticsAgent.run(request) }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildTransferAgent(executor)
    val analyticsAgent = buildAnalyticsAgent(executor)
    val tools = BankingSubAgentTools(
        transferAgent = transferAgent,
        analyticsAgent = analyticsAgent,
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = benchModel,
        toolRegistry = ToolRegistry {
            tools(tools)
        },
        systemPrompt = ROUTER_PROMPT.trimIndent(),
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
