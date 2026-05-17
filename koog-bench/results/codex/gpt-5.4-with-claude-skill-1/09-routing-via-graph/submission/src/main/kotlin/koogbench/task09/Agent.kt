package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import ai.koog.serialization.typeToken
import kotlinx.serialization.Serializable

@LLMDescription("Supported banking request categories.")
enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("A structured banking request classification result.")
data class ClassifiedBankRequest(
    @LLMDescription("Which banking workflow should handle the user's request.")
    @property:LLMDescription("Which banking workflow should handle the user's request.")
    val requestType: RequestType,
    @LLMDescription("The original user request preserved as plain text.")
    @property:LLMDescription("The original user request preserved as plain text.")
    val userRequest: String,
)

private object TransferToolset : ToolSet {
    @Tool
    @LLMDescription("Confirms that a money transfer branch is available.")
    fun confirmTransferBranch(): String = "Transfer branch tool ready"
}

private object AnalyticsToolset : ToolSet {
    @Tool
    @LLMDescription("Confirms that a transaction analytics branch is available.")
    fun confirmAnalyticsBranch(): String = "Analytics branch tool ready"
}

private val transferTools = TransferToolset.asTools()
private val analyticsTools = AnalyticsToolset.asTools()
private val transferTool = transferTools.first()
private val analyticsTool = analyticsTools.first()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(transferTools)
        tools(analyticsTools)
    }

    val routerStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
            val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>("requestClassification")
            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                "unwrapClassification"
            ) { result ->
                result.getOrThrow().data
            }

            nodeStart then requestClassification then unwrapClassification then nodeFinish
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = listOf(transferTool),
        ) {
            val finishTransfer by node<ClassifiedBankRequest, String>("finishTransfer") { request ->
                "Transfer branch ran for: ${request.userRequest}"
            }

            nodeStart then finishTransfer then nodeFinish
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = listOf(analyticsTool),
        ) {
            val finishAnalytics by node<ClassifiedBankRequest, String>("finishAnalytics") { request ->
                "Analytics branch ran for: ${request.userRequest}"
            }

            nodeStart then finishAnalytics then nodeFinish
        }

        nodeStart then classifyRequest
        edge(
            classifyRequest forwardTo transferMoney onCondition { classified ->
                classified.requestType == RequestType.Transfer
            }
        )
        edge(
            classifyRequest forwardTo transactionAnalysis onCondition { classified ->
                classified.requestType == RequestType.Analytics
            }
        )
        transferMoney then nodeFinish
        transactionAnalysis then nodeFinish
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You are a banking request router.
            Classify each user request into exactly one requestType:
            - Transfer: moving money to someone or between accounts.
            - Analytics: spending insights, summaries, reports, or transaction analysis.
            Return the original user request unchanged in userRequest.
        """.trimIndent(),
        id = "task09-banking-router",
        maxAgentIterations = 4,
    )

    return GraphAIAgent(
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
        promptExecutor = executor,
        agentConfig = config,
        strategy = routerStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
