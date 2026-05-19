package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routingStrategy = strategy<String, String>("banking-router") {
        val classificationSubgraph by subgraph<String, ClassifiedBankRequest>("classification-subgraph") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>("classify-request") {
                prompt = prompt("classify-request") {
                    system(
                        """
                        Classify the banking request.
                        Return JSON matching ClassifiedBankRequest.
                        Set requestType to exactly one of: Transfer or Analytics.
                        Preserve the original request in userRequest.
                        """.trimIndent()
                    )
                }
            }

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo nodeFinish())
        }

        val transferSubgraph by subgraph<ClassifiedBankRequest, String>("transfer-subgraph") {
            val transferFinish by nodeFinish<ClassifiedBankRequest, String>("transfer-finish") { classified ->
                "Transfer branch handled request: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo transferFinish)
        }

        val analyticsSubgraph by subgraph<ClassifiedBankRequest, String>("analytics-subgraph") {
            val analyticsFinish by nodeFinish<ClassifiedBankRequest, String>("analytics-finish") { classified ->
                "Analytics branch handled request: ${classified.userRequest}"
            }

            edge(nodeStart forwardTo analyticsFinish)
        }

        edge(nodeStart forwardTo classificationSubgraph)
        edge(classificationSubgraph forwardTo transferSubgraph onCondition { it.requestType == RequestType.Transfer })
        edge(classificationSubgraph forwardTo analyticsSubgraph onCondition { it.requestType == RequestType.Analytics })
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = routingStrategy,
        installFeatures = installExtraFeatures,
    )
}
