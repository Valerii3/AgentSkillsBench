package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.builtins.serializer

private const val TRANSFER_TOOL_NAME = "transferMoney"
private const val ANALYTICS_TOOL_NAME = "analyzeTransactions"

private const val ROUTER_SYSTEM_PROMPT = """
    You are a banking request router.
    Use exactly one tool for each request:
    - transferMoney for sending, moving, or transferring money
    - analyzeTransactions for questions about transaction history, patterns, totals, or analysis
    After the tool result, answer in one short natural language sentence.
""".trimIndent()

private const val TRANSFER_SYSTEM_PROMPT = """
    You handle money transfer requests.
    Respond with a concise confirmation or the next missing detail needed to complete the transfer.
""".trimIndent()

private const val ANALYTICS_SYSTEM_PROMPT = """
    You analyze banking transactions.
    Respond with a concise summary, insight, or answer about the transaction data.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = createSubAgent(
        executor = executor,
        systemPrompt = TRANSFER_SYSTEM_PROMPT,
        agentId = "task10-transfer-agent",
    )

    val analyticsAgent = createSubAgent(
        executor = executor,
        systemPrompt = ANALYTICS_SYSTEM_PROMPT,
        agentId = "task10-analytics-agent",
    )

    val toolRegistry = ToolRegistry {
        tool(createAgentTool(TRANSFER_TOOL_NAME, transferAgent))
        tool(createAgentTool(ANALYTICS_TOOL_NAME, analyticsAgent))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = ROUTER_SYSTEM_PROMPT,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}

private fun createSubAgent(
    executor: PromptExecutor,
    systemPrompt: String,
    agentId: String,
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        toolRegistry = ToolRegistry.EMPTY,
        id = agentId,
        systemPrompt = systemPrompt,
        maxIterations = 2,
    )

private fun createAgentTool(
    name: String,
    agent: AIAgent<String, String>,
): SimpleTool<String> =
    object : SimpleTool<String>(
        argsSerializer = String.serializer(),
        name = name,
        description = "Delegates a banking request to the $name sub-agent.",
    ) {
        override suspend fun execute(args: String): String = agent.run(args)
    }
