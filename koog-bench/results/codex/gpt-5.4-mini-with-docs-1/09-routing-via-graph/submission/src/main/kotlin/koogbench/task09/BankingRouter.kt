package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.builder.node
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("RequestType")
enum class RequestType { Transfer, Analytics }

@Serializable
@SerialName("ClassifiedBankRequest")
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val bankingStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, Result<StructuredResponse<ClassifiedBankRequest>>>(
            name = "classification",
        ) {
            val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>(
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 euros to Daniel for dinner at the restaurant."
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Provide transaction overview for the last month."
                    )
                )
            )

            edge(nodeStart forwardTo requestClassification)
            edge(requestClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(
            name = "transfer-branch",
        ) {
            val respond by node<ClassifiedBankRequest, String>("transfer-response") { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(
            name = "analytics-branch",
        ) {
            val respond by node<ClassifiedBankRequest, String>("analytics-response") { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val classificationSucceeded by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
            "classification-success"
        ) { result ->
            result.getOrThrow().data
        }

        val classificationFailed by node<Result<StructuredResponse<ClassifiedBankRequest>>, String>(
            "classification-failed"
        ) { _ ->
            "Analytics branch handled request: classification failed"
        }

        edge(nodeStart forwardTo classifyRequest)

        edge(classifyRequest forwardTo classificationSucceeded onCondition { it.isSuccess })

        edge(classifyRequest forwardTo classificationFailed onCondition { it.isFailure })

        edge(classificationSucceeded forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })

        edge(classificationSucceeded forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })

        edge(classificationFailed forwardTo nodeFinish)
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = bankingStrategy,
    ) {
        installExtraFeatures()
    }
}
