package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.createAgentTool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val MAX_AGENT_ITERATIONS = 6

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = specializedAgent(
        executor = executor,
        name = "transfer-agent",
        systemPrompt = """
            You handle money transfer requests.
            Read the user's request and respond briefly and naturally.
            Focus only on transfer-related banking actions.
        """.trimIndent(),
    )

    val analyticsAgent = specializedAgent(
        executor = executor,
        name = "analytics-agent",
        systemPrompt = """
            You analyze banking transactions.
            Read the user's request and respond briefly and naturally.
            Focus only on transaction analytics.
        """.trimIndent(),
    )

    return AIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("banking-router") {
                system(
                    """
                        You are a banking request router.
                        If the user wants to send, move, or transfer money, call transferMoney with the full user request.
                        If the user wants to inspect, summarize, classify, or analyze transactions, call analyzeTransactions with the full user request.
                        After the tool result, return a short natural language answer.
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = MAX_AGENT_ITERATIONS,
        ),
    ) {
        installExtraFeatures()
        tool(
            createAgentTool(
                name = "transferMoney",
                agent = transferAgent,
            ),
        )
        tool(
            createAgentTool(
                name = "analyzeTransactions",
                agent = analyticsAgent,
            ),
        )
    }
}

private fun specializedAgent(
    executor: PromptExecutor,
    name: String,
    systemPrompt: String,
): AIAgent<String, String> =
    AIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt(name) {
                system(systemPrompt)
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 3,
        ),
    )
