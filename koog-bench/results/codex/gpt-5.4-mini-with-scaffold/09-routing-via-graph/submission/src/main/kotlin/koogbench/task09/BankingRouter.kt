package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.subgraph
import ai.koog.prompt.dsl.prompt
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
    val bankRouterStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>(name = "classification") {
            val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "request-classification",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 dollars to Alex for dinner.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Show me a summary of my transactions from last month.",
                    ),
                ),
            )

            edge(nodeStart forwardTo requestClassification)
            edge(
                requestClassification forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().data }
            )
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>(name = "transfer-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>(name = "analytics-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled this request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferBranch
                onCondition { it.requestType == RequestType.Transfer }
        )
        edge(
            classifyRequest forwardTo analyticsBranch
                onCondition { it.requestType == RequestType.Analytics }
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task09-banking-router") {
            system(
                """
                You classify banking requests and route them to exactly one branch.
                Transfer requests are about sending or moving money.
                Analytics requests are about reviewing, summarizing, or analyzing transactions.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = bankRouterStrategy,
        agentConfig = agentConfig,
        installFeatures = installExtraFeatures,
    )
}
