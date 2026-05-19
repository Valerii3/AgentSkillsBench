package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.serialization.typeToken

@LLMDescription("Transfer-related tools for the banking assistant.")
public class TransferToolSet : ToolSet {
    @Tool("preview_transfer")
    @LLMDescription("Previews a money transfer without executing it.")
    fun previewTransfer(
        @LLMDescription("The amount of money to preview.")
        amount: String,
        @LLMDescription("The destination recipient.")
        recipient: String,
    ): String = "Preview transfer of $amount to $recipient"
}

@LLMDescription("Analytics tools for the banking assistant.")
public class AnalysisToolSet : ToolSet {
    @Tool("spending_breakdown")
    @LLMDescription("Summarizes spending by category.")
    fun spendingBreakdown(
        @LLMDescription("The spending category to analyze.")
        category: String,
    ): String = "Spending breakdown for $category"
}

private fun createTransferToolRegistry(): ToolRegistry = ToolRegistry {
    tools(TransferToolSet().asTools())
}

private fun createAnalysisToolRegistry(): ToolRegistry = ToolRegistry {
    tools(AnalysisToolSet().asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a banking transfer specialist. Use your tools for transfer-related tasks.",
        toolRegistry = createTransferToolRegistry(),
    )

    val analysisAgentService = AIAgentService(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a banking analytics specialist. Use your tools to analyze transactions and spending.",
        toolRegistry = createAnalysisToolRegistry(),
    )

    val classifierToolRegistry = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Routes requests about sending or transferring money to a transfer specialist agent.",
                inputDescription = "A banking transfer request such as moving money to another person or account.",
                inputType = typeToken<String>(),
            )
        )
        tool(
            analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Routes requests about analyzing transactions, spending, or account activity to an analytics specialist agent.",
                inputDescription = "A banking analytics request such as asking about spending, categories, or transaction patterns.",
                inputType = typeToken<String>(),
            )
        )
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You are a banking request classifier.
            Always route the user's request by calling exactly one tool.
            Use transferMoney for money transfers or sending funds.
            Use analyzeTransactions for questions about spending, transactions, or analytics.
        """.trimIndent(),
        toolRegistry = classifierToolRegistry,
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
