package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeStart
import ai.koog.agents.core.dsl.extension.nodeFinish
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create the graph strategy
    val routerStrategy = strategy<String, String>("banking-router") {
        // Classification node using structured output
        val classifyNode by nodeLLMRequestStructured<ClassifiedBankRequest>(
            name = "classifier"
        )

        // Transfer handling branch
        val transferNode by node<ClassifiedBankRequest, String> { request ->
            "Transfer request handled: ${request.userRequest}. Branch: Transfer"
        }

        // Analytics handling branch
        val analyticsNode by node<ClassifiedBankRequest, String> { request ->
            "Analytics request handled: ${request.userRequest}. Branch: Analytics"
        }

        // Start -> classify
        edge(nodeStart forwardTo classifyNode transformed { "Classify this banking request: $it" })

        // Classify -> transfer (on Transfer type)
        edge(
            classifyNode forwardTo transferNode
                onCondition { result ->
                    result.isSuccess && result.getOrThrow().structure.requestType == RequestType.Transfer
                }
                transformed { it.getOrThrow().structure }
        )

        // Classify -> analytics (on Analytics type)
        edge(
            classifyNode forwardTo analyticsNode
                onCondition { result ->
                    result.isSuccess && result.getOrThrow().structure.requestType == RequestType.Analytics
                }
                transformed { it.getOrThrow().structure }
        )

        // Both branches -> finish
        edge(transferNode forwardTo nodeFinish)
        edge(analyticsNode forwardTo nodeFinish)
    }

    // Create and return the agent
    val agent = GraphAIAgent(
        promptExecutor = executor,
        strategy = routerStrategy
    )

    // Install extra features callback
    agent.installExtraFeatures()

    return agent
}
