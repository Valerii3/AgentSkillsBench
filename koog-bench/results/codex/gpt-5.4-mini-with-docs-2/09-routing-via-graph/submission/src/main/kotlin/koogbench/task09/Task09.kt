package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructuredResponse
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@LLMDescription("A classified banking request.")
data class ClassifiedBankRequest(
    @property:LLMDescription("The type of banking request.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("task09-routing-via-graph") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>(
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 euros to Daniel for dinner."
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Show me my spending trends for last month."
                    ),
                )
            )

            val extractClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest> { result ->
                result.getOrThrow().data
            }

            edge(nodeStart forwardTo requestClassification)
            edge(requestClassification forwardTo extractClassification)
            edge(extractClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled your request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled your request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task09-routing-via-graph") {
            system(
                """
                You route banking requests.
                Classify requests as Transfer when the user wants to send money or move funds.
                Classify requests as Analytics when the user wants transaction analysis, spending summaries, balances, or trends.
                Return only the requested branch response.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = strategy,
    ) {
        installExtraFeatures()
    }
}
