package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val builder = GraphAIAgent.builder<String, String>(executor)
        .nodeLLMRequestStructured(
            id = "classify",
            prompt = { input ->
                """
                Classify the following banking request as either Transfer or Analytics.

                User Request: $input

                Return a JSON response with:
                - requestType: either "Transfer" or "Analytics"
                - userRequest: the original request

                Transfer: requests about sending money, transfers, payments
                Analytics: requests about analyzing, reviewing, or examining transactions
                """.trimIndent()
            },
            outputClass = ClassifiedBankRequest::class,
        )
        .nodeSimple(
            id = "transfer",
            handler = { _: ClassifiedBankRequest -> "Transfer" }
        )
        .nodeSimple(
            id = "analytics",
            handler = { _: ClassifiedBankRequest -> "Analytics" }
        )
        .edge(
            from = "classify",
            to = "transfer",
            condition = { result: ClassifiedBankRequest -> result.requestType == RequestType.Transfer }
        )
        .edge(
            from = "classify",
            to = "analytics",
            condition = { result: ClassifiedBankRequest -> result.requestType == RequestType.Analytics }
        )

    builder.features(installExtraFeatures)
    return builder.build()
}
