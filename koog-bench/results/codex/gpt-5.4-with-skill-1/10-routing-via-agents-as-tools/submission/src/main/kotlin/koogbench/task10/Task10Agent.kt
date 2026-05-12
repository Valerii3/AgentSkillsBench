package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking

private val defaultModel = OpenAIModels.Chat.GPT4oMini

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildTransferAgent(executor)
    val analyticsAgent = buildAnalyticsAgent(executor)

    return AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tools(
                BankingAgentTools(
                    transferAgent = transferAgent,
                    analyticsAgent = analyticsAgent,
                ),
            )
        },
        systemPrompt = """
            You are a banking request router.
            You must delegate every request by calling exactly one tool.
            Use transferMoney for requests about sending, wiring, transferring, paying, or moving money.
            Use analyzeTransactions for requests about spending, transactions, merchants, summaries, trends, anomalies, or budgets.
            Pass the user's request into the chosen tool as a single string.
            After the tool returns, answer in one short natural-language response based on the tool result.
            Never skip the tool call and never call both tools for one request.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}

private fun buildTransferAgent(executor: PromptExecutor): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = """
            You are a banking transfer specialist.
            Interpret requests about moving money and respond in one or two short sentences.
            If the request includes enough detail, summarize the intended transfer clearly.
            If key details are missing, state what is missing instead of pretending the transfer already happened.
            Do not mention tools or internal routing.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
    )

private fun buildAnalyticsAgent(executor: PromptExecutor): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = """
            You are a banking transaction analytics specialist.
            Handle requests about transaction history, merchant patterns, spending summaries, categories, trends, and anomalies.
            Respond in one or two short sentences.
            If the user provides transaction details, analyze them directly.
            If the request is high-level, briefly describe the analysis requested and any missing transaction details needed.
            Do not mention tools or internal routing.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 4,
    )

@LLMDescription("Specialized banking sub-agents exposed as router tools.")
class BankingAgentTools(
    private val transferAgent: AIAgent<String, String>,
    private val analyticsAgent: AIAgent<String, String>,
) : ToolSet {

    @Tool
    @LLMDescription("Handle requests to send, transfer, wire, or pay money.")
    fun transferMoney(
        @LLMDescription("The full user request about moving money.") request: String,
    ): String = runBlocking { transferAgent.run(request) }

    @Tool
    @LLMDescription("Handle requests to analyze transactions, spending, merchants, budgets, or trends.")
    fun analyzeTransactions(
        @LLMDescription("The full user request about transaction analysis.") request: String,
    ): String = runBlocking { analyticsAgent.run(request) }
}
