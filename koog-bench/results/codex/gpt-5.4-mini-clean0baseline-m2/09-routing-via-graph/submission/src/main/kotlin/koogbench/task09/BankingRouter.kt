package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.graph.nodeLLMRequestStructured
import ai.koog.agents.core.agent.graph.strategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

private const val TRANSFER_RESPONSE = "Transfer branch handled the request."
private const val ANALYTICS_RESPONSE = "Analytics branch handled the request."

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("banking-router") {
            system(
                """
                You route banking requests.
                Classify the user request as either Transfer or Analytics.
                Use the user's wording verbatim in the structured result.
                """.trimIndent(),
            )
        },
        model = executor,
    )

    return GraphAIAgent(agentConfig) {
        installExtraFeatures()

        strategy<String, String>("banking-router") {
            val classification = nodeLLMRequestStructured<ClassifiedBankRequest>("classify-request") {
                prompt(
                    """
                    Classify the following banking request as either Transfer or Analytics.
                    Return the structured classification only.

                    Request: {{input}}
                    """.trimIndent(),
                )
            }

            val transferRoute = subgraph("transfer-branch") {
                node("transfer-response") {
                    TRANSFER_RESPONSE
                }
            }

            val analyticsRoute = subgraph("analytics-branch") {
                node("analytics-response") {
                    ANALYTICS_RESPONSE
                }
            }

            edge(startNode, classification)
            edge(classification) { classified ->
                when (classified.requestType) {
                    RequestType.Transfer -> transferRoute
                    RequestType.Analytics -> analyticsRoute
                }
            }
        }
    }
}
