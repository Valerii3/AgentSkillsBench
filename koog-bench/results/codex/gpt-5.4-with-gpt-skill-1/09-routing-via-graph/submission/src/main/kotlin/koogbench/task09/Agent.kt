package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeAppendPrompt
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.serialization.typeToken
import koogbench.benchAgentConfigWithRealModel
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
@LLMDescription("A banking request classified for routing to the correct subgraph.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the user wants to transfer money or analyze transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request preserved for the routed branch.")
    val userRequest: String,
)

@Serializable
@LLMDescription("Arguments for the transfer branch tool.")
private data class TransferArgs(
    @property:LLMDescription("The transfer request to process.")
    val userRequest: String,
)

@Serializable
@LLMDescription("Arguments for the analytics branch tool.")
private data class AnalyticsArgs(
    @property:LLMDescription("The analytics request to process.")
    val userRequest: String,
)

private class TransferBranchTool : SimpleTool<TransferArgs>(
    argsType = typeToken<TransferArgs>(),
    name = "run_transfer_branch",
    description = "Finalize the transfer branch for a classified banking request.",
) {
    override suspend fun execute(args: TransferArgs): String =
        "Transfer branch handled: ${args.userRequest}"
}

private class AnalyticsBranchTool : SimpleTool<AnalyticsArgs>(
    argsType = typeToken<AnalyticsArgs>(),
    name = "run_analytics_branch",
    description = "Finalize the analytics branch for a classified banking request.",
) {
    override suspend fun execute(args: AnalyticsArgs): String =
        "Analytics branch handled: ${args.userRequest}"
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferTool = TransferBranchTool()
    val analyticsTool = AnalyticsBranchTool()

    val graphStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classifyRequest") {
            val classificationPrompt by nodeAppendPrompt<String>("classificationPrompt") {
                system(
                    "Classify the banking request as either Transfer or Analytics. " +
                        "Return the original user request unchanged in userRequest."
                )
            }
            val classifyStructured by nodeLLMRequestStructured<ClassifiedBankRequest>("classifyStructured")
            val unwrapClassification by node<
                Result<ai.koog.prompt.structure.StructuredResponse<ClassifiedBankRequest>>,
                ClassifiedBankRequest
                >("unwrapClassification") { result ->
                result.getOrThrow().data
            }

            nodeStart then classificationPrompt then classifyStructured then unwrapClassification then nodeFinish
        }

        val transferMoney by subgraph<ClassifiedBankRequest, String>(
            name = "transferMoney",
            tools = listOf(transferTool),
        ) {
            val runTransferTool by node<ClassifiedBankRequest, String>("runTransferTool") { classified ->
                llm.writeSession {
                    findTool(TransferBranchTool::class)
                        .execute(TransferArgs(classified.userRequest), config.serializer)
                        .content
                }
            }

            nodeStart then runTransferTool then nodeFinish
        }

        val transactionAnalysis by subgraph<ClassifiedBankRequest, String>(
            name = "transactionAnalysis",
            tools = listOf(analyticsTool),
        ) {
            val runAnalyticsTool by node<ClassifiedBankRequest, String>("runAnalyticsTool") { classified ->
                llm.writeSession {
                    findTool(AnalyticsBranchTool::class)
                        .execute(AnalyticsArgs(classified.userRequest), config.serializer)
                        .content
                }
            }

            nodeStart then runAnalyticsTool then nodeFinish
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferMoney onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo transactionAnalysis onCondition { it.requestType == RequestType.Analytics })
        edge(transferMoney forwardTo nodeFinish)
        edge(transactionAnalysis forwardTo nodeFinish)
    }

    return GraphAIAgent(
        inputType = typeToken<String>(),
        outputType = typeToken<String>(),
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = "You are a banking router that classifies requests and runs exactly one branch.",
            maxIterations = 8,
        ),
        strategy = graphStrategy,
        toolRegistry = ToolRegistry {
            tool(transferTool)
            tool(analyticsTool)
        },
        installFeatures = installExtraFeatures,
    )
}
