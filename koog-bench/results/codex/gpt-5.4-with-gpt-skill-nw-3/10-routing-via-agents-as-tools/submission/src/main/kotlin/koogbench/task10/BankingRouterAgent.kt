package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken

private const val ROUTER_PROMPT_ID = "task10-router"
private const val TRANSFER_PROMPT_ID = "task10-transfer"
private const val ANALYTICS_PROMPT_ID = "task10-analytics"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTool = buildTransferService(executor).createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Handles requests about sending or transferring money between accounts or people.",
        inputDescription = "A natural language money transfer request.",
        inputType = typeToken<String>(),
    )
    val analyticsTool = buildAnalyticsService(executor).createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Handles requests about spending patterns, summaries, anomalies, or transaction analysis.",
        inputDescription = "A natural language transaction analytics request.",
        inputType = typeToken<String>(),
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = ROUTER_PROMPT_ID,
            systemPrompt = """
                You are a banking router.
                Decide whether the user's request is about:
                1. sending or transferring money, or
                2. analyzing transactions or spending.

                You must call exactly one tool:
                - `transferMoney` for sending money
                - `analyzeTransactions` for transaction analysis

                Pass the user's request as-is to the selected tool.
                Do not answer from your own knowledge before calling a tool.
                After the tool returns, answer in short natural language.
            """.trimIndent(),
            maxIterations = 6,
        ),
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
        installFeatures = installExtraFeatures,
    )
}

private fun buildTransferService(executor: PromptExecutor): AIAgentService<String, String, *> =
    AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = TRANSFER_PROMPT_ID,
            systemPrompt = """
                You are a banking transfer specialist.
                The user is asking to send money.
                Provide a short confirmation-style response that reflects the request.
                If details like amount or recipient are ambiguous, still respond helpfully using the information given.
                Keep the response concise and natural.
            """.trimIndent(),
            maxIterations = 3,
        ),
    )

private fun buildAnalyticsService(executor: PromptExecutor): AIAgentService<String, String, *> =
    AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = ANALYTICS_PROMPT_ID,
            systemPrompt = """
                You are a banking transaction analyst.
                The user is asking for transaction analysis, trends, categories, summaries, or anomalies.
                Provide a short natural-language analysis response based on the request.
                If exact data is not supplied, answer as a concise analytical interpretation of what the user asked for.
            """.trimIndent(),
            maxIterations = 3,
        ),
    )

private fun agentConfig(
    promptId: String,
    systemPrompt: String,
    maxIterations: Int,
): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt(promptId) {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = maxIterations,
    )
