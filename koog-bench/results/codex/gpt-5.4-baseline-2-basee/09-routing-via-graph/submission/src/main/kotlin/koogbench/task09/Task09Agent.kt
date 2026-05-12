package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.graphStrategy
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.builder.edge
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
    val strategy = graphStrategy<String, String>("bank-router") {
        val classification = subgraph<String, ClassifiedBankRequest>("classification") {
            val classifyRequest = nodeLLMRequestStructured<ClassifiedBankRequest>("classify-request") { request ->
                """
                Classify the banking request.
                Return structured output as ClassifiedBankRequest.
                Set requestType to exactly one of:
                - Transfer
                - Analytics
                Copy the original request into userRequest.

                Banking request:
                $request
                """.trimIndent()
            }

            edge(from = nodeStart, to = classifyRequest)
            edge(from = classifyRequest, to = nodeFinish)
        }

        val transferBranch = subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val transferResponse = node<ClassifiedBankRequest, String>("transfer-response") { classified ->
                "Transfer branch handled request: ${classified.userRequest}"
            }

            edge(from = nodeStart, to = transferResponse)
            edge(from = transferResponse, to = nodeFinish)
        }

        val analyticsBranch = subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val analyticsResponse = node<ClassifiedBankRequest, String>("analytics-response") { classified ->
                "Analytics branch handled request: ${classified.userRequest}"
            }

            edge(from = nodeStart, to = analyticsResponse)
            edge(from = analyticsResponse, to = nodeFinish)
        }

        edge(from = nodeStart, to = classification)
        edge(
            from = classification,
            to = transferBranch,
            condition = { classified -> classified.requestType == RequestType.Transfer },
        )
        edge(
            from = classification,
            to = analyticsBranch,
            condition = { classified -> classified.requestType == RequestType.Analytics },
        )
        edge(from = transferBranch, to = nodeFinish)
        edge(from = analyticsBranch, to = nodeFinish)
    }

    return instantiateGraphAgent(executor, strategy, installExtraFeatures)
}

private fun instantiateGraphAgent(
    executor: PromptExecutor,
    strategy: Any,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java

    graphAgentClass.constructors
        .sortedByDescending { it.parameterCount }
        .forEach { constructor ->
            val args = ArrayList<Any?>(constructor.parameterCount)
            var strategyConsumed = false
            var executorConsumed = false
            var featuresConsumed = false

            for (parameterType in constructor.parameterTypes) {
                when {
                    !executorConsumed && parameterType.isAssignableFrom(PromptExecutor::class.java) -> {
                        args += executor
                        executorConsumed = true
                    }

                    !executorConsumed && parameterType.isInstance(executor) -> {
                        args += executor
                        executorConsumed = true
                    }

                    !strategyConsumed && parameterType.isInstance(strategy) -> {
                        args += strategy
                        strategyConsumed = true
                    }

                    !featuresConsumed && Function1::class.java.isAssignableFrom(parameterType) -> {
                        args += installExtraFeatures
                        featuresConsumed = true
                    }

                    parameterType == String::class.java -> args += "bank-router"
                    else -> return@forEach
                }
            }

            runCatching {
                @Suppress("UNCHECKED_CAST")
                return constructor.newInstance(*args.toTypedArray()) as AIAgent<String, String>
            }
        }

    error("Unable to instantiate GraphAIAgent with the available constructors.")
}
