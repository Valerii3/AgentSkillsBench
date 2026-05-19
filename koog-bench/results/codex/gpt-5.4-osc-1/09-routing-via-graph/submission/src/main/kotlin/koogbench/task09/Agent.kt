package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructuredWithUserText
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.model.StructureFixingParser
import ai.koog.prompt.structure.StructuredRequest
import ai.koog.prompt.structure.StructuredRequestConfig
import ai.koog.prompt.structure.StructuredResponse
import ai.koog.prompt.structure.json.JsonStructure
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
@SerialName("ClassifiedBankRequest")
@LLMDescription("Structured classification for a banking request.")
data class ClassifiedBankRequest(
    @property:LLMDescription("Whether the banking request is about sending money or analyzing transactions.")
    val requestType: RequestType,
    @property:LLMDescription("The original banking request from the user.")
    val userRequest: String,
)

private val classificationStructure = JsonStructure.create<ClassifiedBankRequest>(
    examples = listOf(
        ClassifiedBankRequest(
            requestType = RequestType.Transfer,
            userRequest = "Send 50 dollars to Alex tomorrow morning.",
        ),
        ClassifiedBankRequest(
            requestType = RequestType.Analytics,
            userRequest = "Analyze my restaurant spending from last month.",
        ),
    ),
)

private val classificationConfig = StructuredRequestConfig(
    default = StructuredRequest.Manual(classificationStructure),
)

private const val SYSTEM_PROMPT = """
You are a banking request router.
Classify each user request into exactly one requestType:
- Transfer: the user wants to send, move, wire, or transfer money.
- Analytics: the user wants analysis, insights, trends, summaries, or review of transactions.
Return structured output only and copy the user's original request into userRequest.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val fixingParser = StructureFixingParser(
        model = OpenAIModels.Chat.GPT4oMini,
        retries = 2,
    )

    val routingStrategy = strategy<String, String>("banking-router") {
        val classificationSubgraph by subgraph<String, ClassifiedBankRequest>(name = "classification-subgraph") {
            val classifyRequest by nodeLLMRequestStructuredWithUserText<ClassifiedBankRequest>(
                name = "classify-request",
                config = classificationConfig,
                fixingParser = fixingParser,
            )
            val classificationFailure by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                name = "classification-failure",
            ) { result ->
                throw IllegalStateException(
                    "Failed to classify banking request.",
                    result.exceptionOrNull(),
                )
            }

            edge(nodeStart forwardTo classifyRequest)
            edge(
                classifyRequest forwardTo nodeFinish
                    onCondition { it.isSuccess }
                    transformed { it.getOrThrow().data },
            )
            edge(
                classifyRequest forwardTo classificationFailure
                    onCondition { it.isFailure },
            )
            edge(classificationFailure forwardTo nodeFinish)
        }

        val transferSubgraph by subgraph<ClassifiedBankRequest, String>(name = "transfer-subgraph") {
            val respondTransfer by node<ClassifiedBankRequest, String>(name = "respond-transfer") { request ->
                "Transfer branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondTransfer)
            edge(respondTransfer forwardTo nodeFinish)
        }

        val analyticsSubgraph by subgraph<ClassifiedBankRequest, String>(name = "analytics-subgraph") {
            val respondAnalytics by node<ClassifiedBankRequest, String>(name = "respond-analytics") { request ->
                "Analytics branch handled request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo respondAnalytics)
            edge(respondAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classificationSubgraph)
        edge(
            classificationSubgraph forwardTo transferSubgraph
                onCondition { it.requestType == RequestType.Transfer },
        )
        edge(
            classificationSubgraph forwardTo analyticsSubgraph
                onCondition { it.requestType == RequestType.Analytics },
        )
        edge(transferSubgraph forwardTo nodeFinish)
        edge(analyticsSubgraph forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
