package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private fun transferAgentService(executor: PromptExecutor): AIAgentService =
    AIAgentService(
        promptExecutor = executor,
        systemPrompt = """
            You are the banking transfer specialist.
            Handle requests about sending, wiring, paying, or moving money.
            Respond as a concise banking assistant in one or two sentences.
            If the request includes an amount, recipient, destination, or timing, reflect those details naturally.
            If core transfer details are missing, state what is missing instead of inventing it.
            Do not perform transaction analysis.
        """.trimIndent(),
    )

private fun analyticsAgentService(executor: PromptExecutor): AIAgentService =
    AIAgentService(
        promptExecutor = executor,
        systemPrompt = """
            You are the transaction analytics specialist.
            Handle requests about spending review, transaction summaries, patterns, categories, totals, or anomalies.
            Provide a short natural-language analysis in one or two sentences.
            If the request does not include enough transaction detail, explain what detail is needed.
            Do not behave like a money transfer assistant.
        """.trimIndent(),
    )

private fun createBankingTools(executor: PromptExecutor): ToolRegistry {
    val transferMoney = transferAgentService(executor).createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles natural-language requests to send, wire, pay, or transfer money.",
        inputDescription = "A user request describing a money transfer.",
        inputType = typeToken<String>(),
    )

    val analyzeTransactions = analyticsAgentService(executor).createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles natural-language requests to analyze transactions, spending, or account activity.",
        inputDescription = "A user request describing transaction analysis needs.",
        inputType = typeToken<String>(),
    )

    return ToolRegistry {
        tool(transferMoney)
        tool(analyzeTransactions)
    }
}

private val routerStrategy = strategy<String, String>("banking-router-strategy") {
    val nodeRouteRequest by nodeLLMRequest()
    val nodeExecuteSelectedTool by nodeExecuteTool()
    val nodeReturnToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeRouteRequest)
    edge(nodeRouteRequest forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeRouteRequest forwardTo nodeExecuteSelectedTool onToolCall { true })
    edge(nodeExecuteSelectedTool forwardTo nodeReturnToolResult)
    edge(nodeReturnToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeReturnToolResult forwardTo nodeExecuteSelectedTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createBankingTools(executor)

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You are a banking router.
            Decide whether the user's request is about transferring money or analyzing transactions.
            For money movement, sending, paying, wiring, or transfer requests, call `transferMoney`.
            For spending review, transaction summaries, totals, trends, categories, or anomaly checks, call `analyzeTransactions`.
            Always call exactly one tool before giving the final answer.
            After the tool responds, return a short natural-language response to the user.
        """.trimIndent(),
        strategy = routerStrategy,
        toolRegistry = toolRegistry,
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
