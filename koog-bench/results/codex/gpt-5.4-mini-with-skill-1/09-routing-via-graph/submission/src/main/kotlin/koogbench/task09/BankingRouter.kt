package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.subgraph
import ai.koog.prompt.executor.clients.openai.OpenAIModels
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routerStrategy = strategy<String, String>("banking-router") {
        val classify by subgraph<String, ClassifiedBankRequest>(name = "classify-request") {
            val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-structured-request",
            )

            edge(nodeStart forwardTo classifyRequest)
            edge(
                classifyRequest forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().structure },
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classify forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routerStrategy,
        systemPrompt = "You route banking requests to a transfer or analytics branch.",
        installFeatures = installExtraFeatures,
    )
}
