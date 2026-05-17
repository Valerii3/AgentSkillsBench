package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolParameterDescriptor
import ai.koog.agents.core.tools.ToolParameterType
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val ROUTER_SYSTEM_PROMPT = """
    You are a banking router.
    For each user request, choose exactly one tool:
    - use transferMoney for sending money, transfers, payments, or similar requests
    - use analyzeTransactions for transaction analysis, spending insights, summaries, or history questions
    After the tool returns, respond with a short natural-language answer.
    Do not answer the request directly without using a tool.
""".trimIndent()

private const val TRANSFER_SYSTEM_PROMPT = """
    You are a money-transfer specialist.
    Handle only transfer requests and reply concisely.
""".trimIndent()

private const val ANALYTICS_SYSTEM_PROMPT = """
    You are a transaction analytics specialist.
    Handle only transaction-analysis requests and reply concisely.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = TRANSFER_SYSTEM_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {}
    )

    val analysisAgentService = AIAgentService(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ANALYTICS_SYSTEM_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {}
    )

    val transferMoneyTool = transferAgentService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Delegates a money-transfer request to the transfer specialist agent.",
        inputDescription = "Single natural-language transfer request.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's transfer request.",
            type = ToolParameterType.String
        )
    )

    val analyzeTransactionsTool = analysisAgentService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Delegates a transaction-analysis request to the analytics specialist agent.",
        inputDescription = "Single natural-language transaction-analysis request.",
        inputDescriptor = ToolParameterDescriptor(
            name = "request",
            description = "The user's transaction-analysis request.",
            type = ToolParameterType.String
        )
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = ROUTER_SYSTEM_PROMPT,
        temperature = 0.0,
        toolRegistry = ToolRegistry {
            tool(transferMoneyTool)
            tool(analyzeTransactionsTool)
        }
    ) {
        installExtraFeatures()
    }
}
