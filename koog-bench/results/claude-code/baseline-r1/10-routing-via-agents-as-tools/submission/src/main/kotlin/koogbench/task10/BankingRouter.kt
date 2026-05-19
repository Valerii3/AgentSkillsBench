package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = createTransferMoneyAgent(executor)
    val analyticsAgent = createAnalyzeTransactionsAgent(executor)

    return GraphAIAgent.builder<String, String>(executor)
        .systemPrompt(
            """
            You are a banking assistant router. Your job is to help users with their banking needs.

            Analyze the user's request and determine if it's about:
            1. Sending/transferring money - use the transferMoney tool
            2. Analyzing/viewing transactions - use the analyzeTransactions tool

            Call the appropriate tool to handle the request, then provide a helpful response based on the result.
            """.trimIndent()
        )
        .tool(
            createAgentTool(
                name = "transferMoney",
                agent = transferAgent,
                description = "Transfer money from one account to another"
            )
        )
        .tool(
            createAgentTool(
                name = "analyzeTransactions",
                agent = analyticsAgent,
                description = "Analyze and view transaction history"
            )
        )
        .features {
            installExtraFeatures()
        }
        .build()
}

private fun createTransferMoneyAgent(executor: PromptExecutor): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>(executor)
        .systemPrompt(
            """
            You are a money transfer specialist. Process the user's request to transfer money.

            The user will provide details about the transfer (amount, recipient, account info, etc).
            Acknowledge the transfer details and provide a confirmation response.
            """.trimIndent()
        )
        .build()
}

private fun createAnalyzeTransactionsAgent(executor: PromptExecutor): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>(executor)
        .systemPrompt(
            """
            You are a transaction analytics specialist. Help the user analyze their transaction history.

            The user will ask about transactions, spending patterns, or similar analytics.
            Provide helpful insights and information about their transactions based on what they ask.
            """.trimIndent()
        )
        .build()
}
