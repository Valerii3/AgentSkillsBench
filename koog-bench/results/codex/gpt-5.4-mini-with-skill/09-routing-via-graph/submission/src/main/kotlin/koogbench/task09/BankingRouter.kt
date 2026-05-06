package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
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
            val instruction by nodeAppendPrompt<String>(name = "classify-instructions") {
                system("Classify the banking request into exactly one type: Transfer or Analytics.")
                system("Preserve the original request text in userRequest.")
            }

            val structured by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-structured",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send \$50 to Alex",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Summarize my card transactions for last week",
                    ),
                ),
            )

            edge(nodeStart forwardTo instruction)
            edge(instruction forwardTo structured)
            edge(
                structured forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().structure },
            )
        }

        val transfer by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val handle by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo handle)
            edge(handle forwardTo nodeFinish)
        }

        val analytics by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val handle by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo handle)
            edge(handle forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo transfer onCondition { it.requestType == RequestType.Transfer })
        edge(classify forwardTo analytics onCondition { it.requestType == RequestType.Analytics })
        edge(transfer forwardTo nodeFinish)
        edge(analytics forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routerStrategy,
        installFeatures = installExtraFeatures,
    )
}
