package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val MAX_ITERATIONS = 8

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-transfer-agent",
            systemPrompt = """
                You are a banking transfer specialist.
                Help only with money movement tasks such as sending funds, moving balances, or paying someone.
                Use your transfer tool when it helps execute or summarize the requested transfer.
                Keep the response focused on the transfer request.
            """.trimIndent(),
        ),
        toolRegistry = ToolRegistry {
            for (toolDefinition in TransferTools().asTools()) {
                tool(toolDefinition)
            }
        },
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-analysis-agent",
            systemPrompt = """
                You are a banking analytics specialist.
                Help only with transaction analysis questions such as spending totals, merchant categories, trends, and summaries.
                Use your analytics tool when it helps analyze or summarize the user's transaction question.
                Keep the response focused on analytics.
            """.trimIndent(),
        ),
        toolRegistry = ToolRegistry {
            for (toolDefinition in AnalysisTools().asTools()) {
                tool(toolDefinition)
            }
        },
    )

    val classifierToolRegistry = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Handle requests to send, transfer, or move money to another person or account.",
                inputDescription = "A banking transfer request, including amount, currency, recipient, or destination account.",
            ),
        )
        tool(
            analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Handle requests to analyze transactions, spending, categories, totals, or trends.",
                inputDescription = "A banking analytics question about transactions, spend, merchants, categories, or summaries.",
            ),
        )
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig(
            promptId = "task10-classifier-agent",
            systemPrompt = """
                You are a banking router that must delegate every request to exactly one specialist tool.
                Choose transferMoney for requests about sending, transferring, wiring, or moving money.
                Choose analyzeTransactions for requests about spending, totals, categories, history, trends, or transaction analysis.
                Do not answer from general knowledge when one of these tools applies; call exactly one tool first.
            """.trimIndent(),
        ),
        toolRegistry = classifierToolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun agentConfig(promptId: String, systemPrompt: String): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt(promptId) {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = MAX_ITERATIONS,
    )

@LLMDescription("Tools for preparing or validating banking transfers.")
private class TransferTools : ToolSet {
    @Tool
    @LLMDescription("Prepare a concise transfer execution summary from the user's transfer request.")
    fun prepareTransfer(
        @LLMDescription("The user's transfer request, including amount, currency, recipient, and destination.")
        request: String,
    ): String = "Prepared transfer request: $request"
}

@LLMDescription("Tools for transaction spending and analytics questions.")
private class AnalysisTools : ToolSet {
    @Tool
    @LLMDescription("Prepare a concise analytics summary for a banking transaction question.")
    fun summarizeAnalytics(
        @LLMDescription("The user's analytics question about spending, categories, merchants, totals, or trends.")
        request: String,
    ): String = "Prepared analytics request: $request"
}
