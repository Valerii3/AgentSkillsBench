package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.core.tools.annotations.LLMDescription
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
@LLMDescription("Structured banking request classification result.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the user wants to send money or analyze transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original user request, preserved verbatim or nearly verbatim.")
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("banking-router-subgraphs") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classify-request") {
            val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-bank-request",
                examples = listOf(
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Send 25 dollars to Alex for dinner.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Transfer,
                        userRequest = "Transfer 100 to Jamie for rent.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Analyze my transactions from last month.",
                    ),
                    ClassifiedBankRequest(
                        requestType = RequestType.Analytics,
                        userRequest = "Show spending trends for groceries this year.",
                    ),
                ),
            )

            val extractClassification by node<
                Result<StructuredResponse<ClassifiedBankRequest>>,
                ClassifiedBankRequest,
            > { result ->
                result.getOrElse { error("Structured classification failed: ${it.message}") }.data
            }

            edge(nodeStart forwardTo classify)
            edge(classify forwardTo extractClassification)
            edge(extractClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val respond by node<ClassifiedBankRequest, String> { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respond)
            edge(respond forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(
            classifyRequest forwardTo transferBranch
                onCondition { it.requestType == RequestType.Transfer },
        )
        edge(
            classifyRequest forwardTo analyticsBranch
                onCondition { it.requestType == RequestType.Analytics },
        )
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = CLASSIFIER_SYSTEM_PROMPT,
        strategy = strategy,
        installFeatures = installExtraFeatures,
    )
}

private const val CLASSIFIER_SYSTEM_PROMPT = """
You are a banking request router.
Classify each user request into exactly one of these request types:
- Transfer: sending money, transferring funds, paying someone
- Analytics: analyzing transactions, summaries, trends, reporting, insights

When producing structured output, keep the original request text in userRequest.
"""
