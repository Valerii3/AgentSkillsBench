package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import kotlinx.serialization.Serializable

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Get the LLM model to use
    val model = getLLModel()

    // Create the transfer money sub-agent
    val transferAgent = createTransferAgent(executor, model)

    // Create the analytics sub-agent
    val analyticsAgent = createAnalyticsAgent(executor, model)

    // Wrap agents as tools - these become callable tools for the router agent
    val transferTool = AgentTool(
        name = "transferMoney",
        description = "Transfer money between accounts. Use this for requests about sending, transferring, or moving money.",
        agent = transferAgent
    )

    val analyticsTool = AgentTool(
        name = "analyzeTransactions",
        description = "Analyze and review transactions. Use this for requests about transaction history, analysis, or insights.",
        agent = analyticsAgent
    )

    // Create router agent with both tools
    val toolRegistry = ToolRegistry {
        tool(transferTool)
        tool(analyticsTool)
    }

    // Create and return the router agent
    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """You are a banking assistant router.
            |Your job is to understand the user's request and delegate it to the appropriate specialized agent.
            |- Use transferMoney tool for requests about sending, transferring, or moving money between accounts.
            |- Use analyzeTransactions tool for requests about transaction history, analysis, or reporting.
            |After delegating to the appropriate tool, summarize the result for the user.""".trimMargin(),
        maxIterations = 5,
        installFeatures = {
            installExtraFeatures()
        }
    )
}

private fun createTransferAgent(executor: PromptExecutor, model: LLModel): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = """You are a specialized money transfer assistant.
            |Handle requests about transferring money between accounts.
            |Provide clear confirmation of transfer details.""".trimMargin(),
        maxIterations = 3
    )
}

private fun createAnalyticsAgent(executor: PromptExecutor, model: LLModel): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry.EMPTY,
        systemPrompt = """You are a specialized transaction analytics assistant.
            |Analyze and report on transactions, spending patterns, and financial insights.
            |Provide detailed analysis and recommendations.""".trimMargin(),
        maxIterations = 3
    )
}

private fun getLLModel(): LLModel {
    return LLModel(
        provider = LLMProvider.OpenAI,
        id = "gpt-4o-mini",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Temperature,
            LLMCapability.Tools
        ),
        contextLength = 128_000L,
        maxOutputTokens = 4_096L
    )
}

class AgentTool(
    private val name: String,
    private val description: String,
    private val agent: AIAgent<String, String>
) : SimpleTool<AgentTool.AgentInput>(
    argsSerializer = AgentInput.serializer(),
    name = name,
    description = description
) {
    @Serializable
    data class AgentInput(val request: String)

    override suspend fun execute(args: AgentInput): String {
        return agent.run(args.request)
    }
}
