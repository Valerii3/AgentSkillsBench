package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.createAgentTool
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

private val routingModel: LLModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "banking-router-mock",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
        LLMCapability.Temperature,
    ),
    contextLength = 8_192,
)

private fun transferAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("transfer-agent") {
            system(
                "You are a banking transfer specialist. Handle transfers, payments, " +
                    "and other money-movement requests."
            )
        },
        model = routingModel,
        maxAgentIterations = 4,
    )

private fun analysisAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("analysis-agent") {
            system(
                "You are a transaction analytics specialist. Analyze spending, categories, " +
                    "merchants, and transaction summaries."
            )
        },
        model = routingModel,
        maxAgentIterations = 4,
    )

private fun classifierAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("classifier-agent") {
            system(
                "You are a banking router. If the user asks to send, transfer, pay, or move " +
                    "money, call transferMoney. If the user asks about spending, restaurants, " +
                    "categories, totals, or transaction analysis, call analyzeTransactions. " +
                    "Never answer directly when one of those tools applies."
            )
        },
        model = routingModel,
        maxAgentIterations = 4,
    )

private fun transferSupportTool(request: String): String =
    "Transfer support acknowledged: $request"

private fun analyticsSupportTool(request: String): String =
    "Analytics support acknowledged: $request"

private fun buildTransferAgentService(executor: PromptExecutor) = AIAgentService(
    promptExecutor = executor,
    agentConfig = transferAgentConfig(),
    toolRegistry = ToolRegistry {
        tool(
            ::transferSupportTool,
            name = "transferSupportTool",
            description = "Supports transfer-related preparation for the transfer agent."
        )
    },
)

private fun buildAnalysisAgentService(executor: PromptExecutor) = AIAgentService(
    promptExecutor = executor,
    agentConfig = analysisAgentConfig(),
    toolRegistry = ToolRegistry {
        tool(
            ::analyticsSupportTool,
            name = "analyticsSupportTool",
            description = "Supports transaction analytics preparation for the analysis agent."
        )
    },
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentService = buildTransferAgentService(executor)
    val analysisAgentService = buildAnalysisAgentService(executor)

    val classifierToolRegistry = ToolRegistry {
        tool(
            transferAgentService.createAgentTool(
                agentName = "transferMoney",
                agentDescription = "Specialized agent for banking transfers and sending money.",
                inputDescription = "A transfer request such as sending money to a recipient."
            )
        )
        tool(
            analysisAgentService.createAgentTool(
                agentName = "analyzeTransactions",
                agentDescription = "Specialized agent for transaction analytics and spending questions.",
                inputDescription = "A transaction analysis question such as spending by category."
            )
        )
    }

    val classifierService = AIAgentService(
        promptExecutor = executor,
        agentConfig = classifierAgentConfig(),
        toolRegistry = classifierToolRegistry,
        installFeatures = installExtraFeatures,
    )

    return classifierService.createAgentBlocking()
}
