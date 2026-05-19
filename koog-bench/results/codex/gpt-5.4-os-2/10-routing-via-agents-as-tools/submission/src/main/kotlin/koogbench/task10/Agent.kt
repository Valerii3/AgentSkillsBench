package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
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
            You are a banking specialist for money transfers.
            Handle requests about sending money, recipients, amounts, currencies, and payment routing.
            Use your transfer tools when they help, then answer briefly.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tools(TransferTools())
        },
        maxIterations = 6,
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking specialist for transaction analytics.
            Handle spending summaries, categories, trends, totals, and transaction analysis questions.
            Use your analytics tools when they help, then answer briefly.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tools(AnalysisTools())
        },
        maxIterations = 6,
    )

    val transferAgentTool = transferAgentService.createAgentTool(
        agentName = "transferMoney",
        agentDescription = "Use this for money transfer requests such as sending money to someone, moving funds, or paying a recipient.",
        inputDescription = "A natural-language banking transfer request describing the amount, currency, and recipient.",
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
    )

    val analysisAgentTool = analysisAgentService.createAgentTool(
        agentName = "analyzeTransactions",
        agentDescription = "Use this for transaction analytics questions such as spending totals, categories, merchant analysis, or budgeting insights.",
        inputDescription = "A natural-language banking analytics question about transactions or spending.",
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
    )

    val classifierAgent = AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking router.
            Classify each user request into exactly one of these actions:
            - transferMoney for money movement, payment, or transfer requests
            - analyzeTransactions for spending, category, trend, or transaction analytics questions
            Do not answer directly when one of these tools fits. Call exactly one tool.
        """.trimIndent(),
        toolRegistry = ToolRegistry {
            tool(transferAgentTool)
            tool(analysisAgentTool)
        },
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )

    return classifierAgent
}

public class TransferTools : ToolSet {
    @Tool
    fun transferGuide(): String =
        "Transfer workflow: collect recipient, amount, currency, and confirmation before submitting the transfer."
}

public class AnalysisTools : ToolSet {
    @Tool
    fun spendingCategoriesGuide(): String =
        "Analytics workflow: group transactions by category, merchant, and date range to compute totals and trends."
}
