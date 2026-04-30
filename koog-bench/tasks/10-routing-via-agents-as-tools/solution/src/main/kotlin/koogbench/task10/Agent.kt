package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

private object DoTransferTool :
    SimpleTool<DoTransferTool.Args>(Args.serializer(), name = "doTransfer", description = "stub") {
    @Serializable data class Args(@property:LLMDescription("p") val purpose: String = "")
    override suspend fun execute(args: Args): String = "Transfer executed"
}

private object DoAnalyticsTool :
    SimpleTool<DoAnalyticsTool.Args>(Args.serializer(), name = "doAnalytics", description = "stub") {
    @Serializable data class Args(@property:LLMDescription("q") val query: String = "")
    override suspend fun execute(args: Args): String = "Analytics executed"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You handle banking transfers.",
        temperature = 0.0,
        toolRegistry = ToolRegistry { tool(DoTransferTool) },
    )

    val analysisAgentService = AIAgentService<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You analyze user transactions.",
        temperature = 0.0,
        toolRegistry = ToolRegistry { tool(DoAnalyticsTool) },
    )

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = ToolRegistry {
            tool(
                transferAgentService.createAgentTool<String, String>(
                    agentName = "transferMoney",
                    agentDescription = "Transfers money for the user",
                    inputDescription = "Transfer request",
                ),
            )
            tool(
                analysisAgentService.createAgentTool<String, String>(
                    agentName = "analyzeTransactions",
                    agentDescription = "Analyzes user transactions",
                    inputDescription = "Analytics request",
                ),
            )
        },
        systemPrompt = "Pick the right sub-agent for the user's banking request.",
    ) {
        installExtraFeatures()
    }
}
