package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.dsl.prompt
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
            val nodeClassify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "structured-classifier",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 200 dollars to my checking account.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Show me spending trends for the last 30 days.",
                    ),
                ),
            )

            edge(nodeStart forwardTo nodeClassify)
            edge(
                nodeClassify forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().structure }
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val nodeReply by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo nodeReply)
            edge(nodeReply forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val nodeReply by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled: ${request.userRequest}"
            }

            edge(nodeStart forwardTo nodeReply)
            edge(nodeReply forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classify forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("banking-router") {
                system(
                    """
                    You are a banking router.
                    Classify each user request into exactly one request type:
                    - Transfer: sending money, moving funds, payments, or transfers.
                    - Analytics: reviewing, summarizing, or analyzing transactions.

                    Preserve the original user request in the structured output.
                    """.trimIndent(),
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 4,
        ),
        strategy = routerStrategy,
        installFeatures = installExtraFeatures,
    )
}
