package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.graphAIAgent
import ai.koog.agents.core.graph.node.nodeLLMRequestStructured
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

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
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    graphAIAgent<String, String>(
        executor = executor,
    ) {
        installExtraFeatures()

        val classifiedRequest = nodeLLMRequestStructured<ClassifiedBankRequest>(
            name = "classify-bank-request",
            prompt = prompt("bank-routing-classifier") {
                system(
                    """
                    You classify a banking request into exactly one of two types:
                    Transfer: sending or moving money.
                    Analytics: analyzing transactions, spending, balances, or patterns.

                    Classify the current user request and return structured output only.
                    """.trimIndent(),
                )
            },
        )

        when (classifiedRequest.requestType) {
            RequestType.Transfer -> TRANSFER_RESPONSE
            RequestType.Analytics -> ANALYTICS_RESPONSE
        }
    }
