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
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private val defaultModel = OpenAIModels.Chat.GPT4o

private val routerStrategy = strategy<String, String>("banking-router") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

private const val routerSystemPrompt = """
You are a banking router.
You must call exactly one tool for every user request before producing a final answer.

Use transferMoney when the request is about sending, transferring, wiring, paying, or moving money.
Use analyzeTransactions when the request is about transactions, spending analysis, budgeting, merchant summaries, unusual charges, trends, or account activity insights.

After the tool responds, return a short natural language answer based on the tool result.
Do not answer directly without using a tool.
"""

private const val transferAgentPrompt = """
You handle money transfer requests for a banking assistant.
Read the user's request and respond with a short, natural language transfer summary.
Mention the transfer action, the recipient or destination if present, and the amount if present.
If critical transfer details are missing, briefly state what is missing.
Do not provide transaction analytics.
"""

private const val analyticsAgentPrompt = """
You analyze banking transactions for a banking assistant.
Read the user's request and respond with a short, natural language analytics summary.
Focus on spending patterns, merchants, categories, unusual activity, totals, or trends requested by the user.
If the request lacks enough analytical detail, briefly state what information is needed.
Do not provide money transfer instructions.
"""

private fun createTransferAgentService(executor: PromptExecutor): AIAgentService =
    AIAgentService(
        promptExecutor = executor,
        llmModel = defaultModel,
        systemPrompt = transferAgentPrompt,
    )

private fun createAnalyticsAgentService(executor: PromptExecutor): AIAgentService =
    AIAgentService(
        promptExecutor = executor,
        llmModel = defaultModel,
        systemPrompt = analyticsAgentPrompt,
    )

private fun createBankingToolRegistry(executor: PromptExecutor): ToolRegistry {
    val transferTool = createTransferAgentService(executor).createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles requests about transferring or sending money.",
        inputDescription = "A single natural language banking request about moving money.",
        inputType = typeToken<String>(),
    )

    val analyticsTool = createAnalyticsAgentService(executor).createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles requests about transaction analysis and spending insights.",
        inputDescription = "A single natural language banking request about transactions or analytics.",
        inputType = typeToken<String>(),
    )

    return ToolRegistry {
        tool(transferTool)
        tool(analyticsTool)
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        systemPrompt = routerSystemPrompt,
        maxIterations = 4,
        strategy = routerStrategy,
        toolRegistry = createBankingToolRegistry(executor),
    ) {
        installExtraFeatures()
    }
