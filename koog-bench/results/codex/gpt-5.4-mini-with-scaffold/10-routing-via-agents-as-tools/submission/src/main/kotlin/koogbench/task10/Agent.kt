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

private const val ROUTER_PROMPT = """
    You are a banking router.
    If the user request is about sending money, call the transferMoney tool.
    If the user request is about analyzing transactions, call the analyzeTransactions tool.
    Always route the request to exactly one matching tool before answering.
    After the tool responds, give a short natural-language response.
""".trimIndent()

private const val TRANSFER_PROMPT = """
    You are a money transfer specialist.
    Respond briefly and naturally to requests about sending money.
""".trimIndent()

private const val ANALYTICS_PROMPT = """
    You are a transaction analysis specialist.
    Respond briefly and naturally to requests about transaction analysis.
""".trimIndent()

private fun createTransferMoneyTool(executor: PromptExecutor) = AIAgentService(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4o,
    systemPrompt = TRANSFER_PROMPT,
).createAgentTool(
    agentName = "transferMoney",
    agentDescription = "Handles user requests about sending money.",
    inputDescription = "A single banking request related to a money transfer.",
    inputType = typeToken<String>(),
)

private fun createAnalyzeTransactionsTool(executor: PromptExecutor) = AIAgentService(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4o,
    systemPrompt = ANALYTICS_PROMPT,
).createAgentTool(
    agentName = "analyzeTransactions",
    agentDescription = "Handles user requests about transaction analytics.",
    inputDescription = "A single banking request related to transaction analysis.",
    inputType = typeToken<String>(),
)

private fun routerStrategy() = strategy<String, String>("banking-router") {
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tool(createTransferMoneyTool(executor))
        tool(createAnalyzeTransactionsTool(executor))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = ROUTER_PROMPT,
        strategy = routerStrategy(),
        toolRegistry = toolRegistry,
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
