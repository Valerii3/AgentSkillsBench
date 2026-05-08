package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.structure.StructureFixingParser
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
@SerialName("RequestType")
@LLMDescription("Type of banking request: Transfer or Analytics.")
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("A banking request classified into a routing branch.")
data class ClassifiedBankRequest(
    @property:LLMDescription("The classified request type.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request text.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("banking-router") {
        val classify by subgraph<String, ClassifiedBankRequest>(name = "classify-request") {
            val prepareRequest by node<String, String> { userRequest ->
                """
                Classify the banking request into one of two request types:
                - Transfer: the user wants to send or move money.
                - Analytics: the user wants to analyze spending, transactions, or account activity.

                Return a ClassifiedBankRequest with:
                - requestType set to Transfer or Analytics
                - userRequest copied exactly from the original request

                User request:
                $userRequest
                """.trimIndent()
            }

            val requestClassification by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "bank-request-classifier",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 euros to Daniel for dinner."
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Show me my spending on restaurants this month."
                    ),
                ),
                fixingParser = StructureFixingParser(
                    model = OpenAIModels.Chat.GPT4oMini,
                    retries = 2,
                ),
            )

            edge(nodeStart forwardTo prepareRequest)
            edge(prepareRequest forwardTo requestClassification)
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

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classify forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You route banking requests by first classifying them as Transfer or Analytics.",
        strategy = strategy,
        temperature = 0.0,
        maxIterations = 5,
        installFeatures = installExtraFeatures,
    )
}
