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
    val transferAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking transfer specialist.
            Handle only money transfer requests such as sending, wiring, or moving funds.
            Answer in 1-2 short sentences.
            If the request lacks details, state the missing transfer details briefly.
        """.trimIndent(),
        maxIterations = 4,
    )

    val analyticsAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking transaction analytics specialist.
            Handle only requests about spending analysis, transaction review, summaries, patterns, anomalies, or budgeting insights.
            Answer in 1-2 short sentences.
            If the request lacks specifics, provide a brief best-effort analysis prompt for what should be reviewed.
        """.trimIndent(),
        maxIterations = 4,
    )

    val transferTool = AIAgentService
        .fromAgent(transferAgent)
        .createAgentTool(
            agentName = "transferMoney",
            agentDescription = "Handles requests to send, transfer, or move money between accounts or recipients.",
            inputDescription = "A natural language money transfer request.",
            inputType = typeToken<String>(),
            outputType = typeToken<String>(),
        )

    val analyticsTool = AIAgentService
        .fromAgent(analyticsAgent)
        .createAgentTool(
            agentName = "analyzeTransactions",
            agentDescription = "Handles requests to analyze transactions, spending, or account activity.",
            inputDescription = "A natural language transaction analysis request.",
            inputType = typeToken<String>(),
            outputType = typeToken<String>(),
        )

    val routerTools = ToolRegistry {
        tool(transferTool)
        tool(analyticsTool)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = routerTools,
        systemPrompt = """
            You are a banking request router.
            For every user request, call exactly one tool before answering:
            - Use transferMoney for requests about sending, wiring, paying, or moving money.
            - Use analyzeTransactions for requests about spending analysis, transaction review, summaries, trends, or suspicious activity.
            After the tool returns, provide a short natural language answer based on that result.
            Do not answer directly without first calling one of the available tools.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
