package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import koogbench.benchAgentConfigWithRealModel
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("RequestType")
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("A banking request classified as either money transfer or transaction analytics.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the request is about sending money or analyzing transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The user's original banking request.")
    val userRequest: String,
)

private const val SYSTEM_PROMPT = """
You classify banking requests for routing.

Choose Transfer when the user wants to send, transfer, wire, pay, or move money.
Choose Analytics when the user wants insights, summaries, reports, spending analysis, trends, or transaction review.

Always preserve the user's request text in userRequest.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routingStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val classifyStructured by nodeLLMRequestStructured<ClassifiedBankRequest>(
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 dollars to Maya for dinner.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Analyze my spending categories for the last month.",
                    ),
                ),
            )

            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest> { result ->
                if (result.isSuccess) {
                    result.getOrThrow().data
                } else {
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Classification failed",
                    )
                }
            }

            edge(nodeStart forwardTo classifyStructured)
            edge(classifyStructured forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val buildTransferResponse by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo buildTransferResponse)
            edge(buildTransferResponse forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val buildAnalyticsResponse by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo buildAnalyticsResponse)
            edge(buildAnalyticsResponse forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = routingStrategy,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = SYSTEM_PROMPT,
            maxIterations = 10,
        ),
    ) {
        installExtraFeatures()
    }
}
