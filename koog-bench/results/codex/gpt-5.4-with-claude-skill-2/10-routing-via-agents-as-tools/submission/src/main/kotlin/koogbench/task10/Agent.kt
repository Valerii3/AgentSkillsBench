package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private class TransferTools {
    @Tool
    @LLMDescription("Prepare or confirm a money transfer request before execution.")
    fun prepareTransfer(
        @LLMDescription("The transfer request, including amount, currency, and recipient.")
        request: String,
    ): String = "Prepared transfer request: $request"
}

private class AnalysisTools {
    @Tool
    @LLMDescription("Summarize transaction activity for a spending or analytics question.")
    fun summarizeTransactions(
        @LLMDescription("The analytics question or transaction analysis request.")
        question: String,
    ): String = "Transaction analysis request noted: $question"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTools = TransferTools()
    val transferAgentService =
        AIAgentService(
            promptExecutor = executor,
            llmModel = OpenAIModels.Chat.GPT4oMini,
            toolRegistry = ToolRegistry {
                tool(
                    TransferTools::prepareTransfer,
                    thisRef = transferTools,
                    name = "prepareTransfer",
                    description = "Use for transfer requests such as sending money to a recipient.",
                )
            },
            systemPrompt =
                """
                You are a banking transfers specialist.
                Handle money transfers, payouts, and send-money requests.
                Use the transfer tool when it helps, then answer the user briefly.
                """.trimIndent(),
            maxIterations = 6,
        )

    val analysisTools = AnalysisTools()
    val analysisAgentService =
        AIAgentService(
            promptExecutor = executor,
            llmModel = OpenAIModels.Chat.GPT4oMini,
            toolRegistry = ToolRegistry {
                tool(
                    AnalysisTools::summarizeTransactions,
                    thisRef = analysisTools,
                    name = "summarizeTransactions",
                    description = "Use for analytics questions about spending, categories, or transaction history.",
                )
            },
            systemPrompt =
                """
                You are a banking analytics specialist.
                Handle transaction analysis, spending summaries, merchant/category totals, and budgeting questions.
                Use the analytics tool when it helps, then answer the user briefly.
                """.trimIndent(),
            maxIterations = 6,
        )

    val classifierRegistry =
        ToolRegistry {
            tool(
                transferAgentService.createAgentTool(
                    agentName = "transferMoney",
                    agentDescription = "Delegate transfer requests like sending money to a person or account.",
                    inputDescription = "The user's money transfer request.",
                )
            )
            tool(
                analysisAgentService.createAgentTool(
                    agentName = "analyzeTransactions",
                    agentDescription = "Delegate transaction analytics questions such as spending totals or category analysis.",
                    inputDescription = "The user's banking analytics question.",
                )
            )
        }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = classifierRegistry,
        systemPrompt =
            """
            You are a banking request router.
            Classify each user request into exactly one domain:
            - transfers or send-money requests: call transferMoney
            - transaction analytics or spending questions: call analyzeTransactions
            Always delegate by calling exactly one of those tools.
            """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
