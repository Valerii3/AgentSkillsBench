package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = AIAgent(
        executor = executor,
        prompt = prompt("transfer-money-agent") {
            system(
                """
                You handle only money transfer requests.
                Reply briefly and directly to the user.
                If details are missing, ask for the minimum needed clarification.
                """.trimIndent(),
            )
        },
    )

    val analyticsAgent = AIAgent(
        executor = executor,
        prompt = prompt("analyze-transactions-agent") {
            system(
                """
                You handle only transaction analysis requests.
                Reply briefly and directly to the user.
                Summarize the request and any likely analysis outcome.
                """.trimIndent(),
            )
        },
    )

    val transferMoney = createAgentTool(
        name = "transferMoney",
        agent = transferAgent,
    )

    val analyzeTransactions = createAgentTool(
        name = "analyzeTransactions",
        agent = analyticsAgent,
    )

    return GraphAIAgent(
        executor = executor,
        prompt = prompt("banking-router") {
            system(
                """
                You are a banking router.
                Classify each user request into exactly one of two categories:
                - money transfer requests, which must be handled by transferMoney
                - transaction analysis requests, which must be handled by analyzeTransactions

                Always use the matching tool before responding.
                Return a short natural language response after the tool result.
                """.trimIndent(),
            )
        },
        tools = listOf(
            transferMoney,
            analyzeTransactions,
        ),
    ) {
        installExtraFeatures()
    }
}
