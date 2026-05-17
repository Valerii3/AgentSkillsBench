package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge.forwardTo
import ai.koog.agents.core.dsl.builder.edge.onCondition
import ai.koog.agents.core.dsl.builder.node.node
import ai.koog.agents.core.dsl.builder.node.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.builder.strategy.strategy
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
    val routerStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                prompt("bank-request-classifier") {
                    system(
                        """
                        Classify a banking request.
                        Return requestType = Transfer only when the user wants to send or move money.
                        Return requestType = Analytics only when the user wants to inspect, summarize,
                        explain, categorize, or analyze transactions.
                        Always copy the original request into userRequest.
                        """.trimIndent(),
                    )
                    user("{input}")
                },
            )

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val respond by node<ClassifiedBankRequest, String>("transfer-response") { request ->
                "Transfer branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val respond by node<ClassifiedBankRequest, String>("analytics-response") { request ->
                "Analytics branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferBranch onCondition {
                it.requestType == RequestType.Transfer
            },
        )
        edge(
            classifyRequest forwardTo analyticsBranch onCondition {
                it.requestType == RequestType.Analytics
            },
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = routerStrategy,
        installFeatures = installExtraFeatures,
    )
}
