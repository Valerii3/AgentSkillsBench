package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private const val CLASSIFIER_PROMPT = """
You are a banking router.

Classify each user request and delegate it to exactly one specialized tool:
- Use transferMoney for sending, moving, or paying money to someone.
- Use analyzeTransactions for questions about spending patterns, totals, categories, or transaction history.

Do not answer directly when a tool applies.
"""

private const val TRANSFER_PROMPT = """
You are a transfer specialist.
Handle money transfer requests carefully and return a concise transfer summary.
"""

private const val ANALYTICS_PROMPT = """
You are a transaction analytics specialist.
Answer questions about spending, categories, totals, and transaction summaries concisely.
"""

@LLMDescription("Tools for handling transfer-related banking requests.")
class TransferTools : ToolSet {
    @Tool
    @LLMDescription("Prepare a short confirmation for a requested money transfer.")
    fun prepareTransferConfirmation(
        @LLMDescription("Transfer request, including the recipient and amount")
        request: String,
    ): String = "Prepared transfer confirmation for: $request"
}

@LLMDescription("Tools for handling transaction analytics questions.")
class AnalyticsTools : ToolSet {
    @Tool
    @LLMDescription("Summarize a transaction analytics request.")
    fun summarizeTransactionQuestion(
        @LLMDescription("Analytics question about spending or transactions")
        request: String,
    ): String = "Prepared analytics summary for: $request"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("transfer-agent") { system(TRANSFER_PROMPT) },
            model = OpenAIModels.Chat.GPT4o,
            maxAgentIterations = 8,
        ),
        toolRegistry = ToolRegistry {
            tools(TransferTools())
        },
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("analysis-agent") { system(ANALYTICS_PROMPT) },
            model = OpenAIModels.Chat.GPT4o,
            maxAgentIterations = 8,
        ),
        toolRegistry = ToolRegistry {
            tools(AnalyticsTools())
        },
    )

    val classifierTools = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Route a transfer request to the transfer specialist agent.",
                inputDescription = "A banking request describing a money transfer to perform.",
            )
        )
        tool(
            analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Route a transaction analytics question to the analytics specialist agent.",
                inputDescription = "A banking question about spending, categories, totals, or transaction history.",
            )
        )
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        toolRegistry = classifierTools,
        systemPrompt = CLASSIFIER_PROMPT,
        temperature = 0.0,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
