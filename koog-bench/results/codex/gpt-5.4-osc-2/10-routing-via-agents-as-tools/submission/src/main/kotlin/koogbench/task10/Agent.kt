package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You handle banking money-transfer requests.
            The user input is a raw request to send or transfer money.
            Reply with one short natural-language response.
            If the request includes a recipient, destination, or amount, mention them.
            If key transfer details are missing, briefly say what is missing.
            Do not analyze spending habits or transaction history.
        """.trimIndent(),
        maxIterations = 6,
    )

    val analyticsAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You handle banking transaction-analysis requests.
            The user input is a raw request about spending patterns, transaction summaries,
            suspicious activity, budgeting, categories, merchants, trends, or history.
            Reply with one short natural-language response.
            If the request lacks enough context, briefly state what analysis would be useful.
            Do not present the task as a transfer or payment execution.
        """.trimIndent(),
        maxIterations = 6,
    )

    val transferMoneyTool = transferAgentService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles requests to send, move, or transfer money between people or accounts.",
        inputDescription = "A user's money transfer request.",
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
    )

    val analyzeTransactionsTool = analyticsAgentService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles requests to analyze transaction history, spending, trends, or suspicious activity.",
        inputDescription = "A user's transaction analysis request.",
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking router.
            Your job is to choose exactly one specialized tool for each user request.

            Use `transferMoney` for requests about:
            - sending money
            - paying someone
            - wiring funds
            - moving money between accounts
            - transfers, ACH, Zelle, Venmo-like transfer intents

            Use `analyzeTransactions` for requests about:
            - spending summaries
            - transaction history
            - budgets or categories
            - suspicious or unusual activity
            - trends, merchants, totals, or analytics

            Always call exactly one tool before answering.
            Never answer from your own knowledge when a tool can handle the request.
            After the tool returns, produce a short natural-language response based on that result.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tool(transferMoneyTool)
            tool(analyzeTransactionsTool)
        },
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }
}
