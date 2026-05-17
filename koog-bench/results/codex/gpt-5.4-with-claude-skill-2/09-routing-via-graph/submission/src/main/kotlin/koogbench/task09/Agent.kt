package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.onCondition
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.builder.transformed
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("Structured classification of a banking request.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the user is asking for a transfer or analytics.")
    val requestType: RequestType,
    @property:LLMDescription("The original banking request from the user.")
    val userRequest: String,
)

@LLMDescription("Transfer-only banking tools.")
private object TransferTools : ToolSet {
    @Tool
    @LLMDescription("Prepare a transfer operation.")
    fun prepareTransfer(
        @LLMDescription("The transfer request to prepare.")
        request: String,
    ): String = "Prepared transfer for: $request"
}

@LLMDescription("Analytics-only banking tools.")
private object AnalyticsTools : ToolSet {
    @Tool
    @LLMDescription("Prepare a transaction analytics operation.")
    fun prepareAnalytics(
        @LLMDescription("The analytics request to prepare.")
        request: String,
    ): String = "Prepared analytics for: $request"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTools = TransferTools.asTools()
    val analyticsTools = AnalyticsTools.asTools()

    val toolRegistry = ToolRegistry {
        tools(TransferTools)
        tools(AnalyticsTools)
    }

    val routingStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>("classify-request")

            edge(nodeStart forwardTo classify)
            edge(
                classify forwardTo nodeFinish transformed { result ->
                    result.getOrThrow().structure
                },
            )
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = transferTools,
        ) {
            val completeTransfer by node<ClassifiedBankRequest, String>("complete-transfer") { request ->
                "Transfer branch ran for: ${request.userRequest}"
            }

            edge(nodeStart forwardTo completeTransfer)
            edge(completeTransfer forwardTo nodeFinish)
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = analyticsTools,
        ) {
            val completeAnalytics by node<ClassifiedBankRequest, String>("complete-analytics") { request ->
                "Analytics branch ran for: ${request.userRequest}"
            }

            edge(nodeStart forwardTo completeAnalytics)
            edge(completeAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferMoney onCondition { request ->
                request.requestType == RequestType.Transfer
            },
        )
        edge(
            classifyRequest forwardTo transactionAnalysis onCondition { request ->
                request.requestType == RequestType.Analytics
            },
        )
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = """
                You are a banking router.
                Classify each user request as exactly one of:
                - Transfer
                - Analytics
                Return the original user request unchanged in userRequest.
            """.trimIndent(),
        ),
        strategy = routingStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
