package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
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
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

private sealed interface ClassificationResult {
    data class Success(val request: ClassifiedBankRequest) : ClassificationResult
    data class Failure(val message: String) : ClassificationResult
}

private val classificationExamples = listOf(
    ClassifiedBankRequest(
        requestType = RequestType.Transfer,
        userRequest = "Send 250 dollars to Maya tomorrow morning.",
    ),
    ClassifiedBankRequest(
        requestType = RequestType.Transfer,
        userRequest = "Transfer 40 euros from checking to savings.",
    ),
    ClassifiedBankRequest(
        requestType = RequestType.Analytics,
        userRequest = "Summarize my restaurant spending for the last 30 days.",
    ),
    ClassifiedBankRequest(
        requestType = RequestType.Analytics,
        userRequest = "Analyze my recent transactions and flag unusual activity.",
    ),
)

private val routingStrategy = strategy<String, String>("bank-routing-via-graph") {
    val classifySubgraph by subgraph<String, ClassificationResult>(name = "classification-subgraph") {
        val classify by nodeLLMRequestStructured<ClassifiedBankRequest>(
            name = "classify-request",
            examples = classificationExamples,
        )
        val normalize by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassificationResult> { result ->
            result.fold(
                onSuccess = { ClassificationResult.Success(extractStructuredRequest(it)) },
                onFailure = { error ->
                    ClassificationResult.Failure(error.message ?: "Classification failed.")
                },
            )
        }

        edge(nodeStart forwardTo classify)
        edge(classify forwardTo normalize)
        edge(normalize forwardTo nodeFinish)
    }

    val transferSubgraph by subgraph<ClassifiedBankRequest, String>(name = "transfer-subgraph") {
        val respond by node<ClassifiedBankRequest, String> { request ->
            "Transfer branch handled request: ${request.userRequest}"
        }

        edge(nodeStart forwardTo respond)
        edge(respond forwardTo nodeFinish)
    }

    val analyticsSubgraph by subgraph<ClassifiedBankRequest, String>(name = "analytics-subgraph") {
        val respond by node<ClassifiedBankRequest, String> { request ->
            "Analytics branch handled request: ${request.userRequest}"
        }

        edge(nodeStart forwardTo respond)
        edge(respond forwardTo nodeFinish)
    }

    val classificationFailure by node<ClassificationResult.Failure, String> { failure ->
        "Classification failed: ${failure.message}"
    }

    edge(nodeStart forwardTo classifySubgraph)
    edge(
        classifySubgraph forwardTo transferSubgraph
            onCondition { it is ClassificationResult.Success && it.request.requestType == RequestType.Transfer }
            transformed { (it as ClassificationResult.Success).request },
    )
    edge(
        classifySubgraph forwardTo analyticsSubgraph
            onCondition { it is ClassificationResult.Success && it.request.requestType == RequestType.Analytics }
            transformed { (it as ClassificationResult.Success).request },
    )
    edge(
        classifySubgraph forwardTo classificationFailure
            onCondition { it is ClassificationResult.Failure }
            transformed { it as ClassificationResult.Failure },
    )
    edge(transferSubgraph forwardTo nodeFinish)
    edge(analyticsSubgraph forwardTo nodeFinish)
    edge(classificationFailure forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        systemPrompt =
            """
            You classify banking requests for a router.
            Return structured output as ClassifiedBankRequest.
            Choose Transfer when the user wants to move money.
            Choose Analytics when the user wants analysis, summaries, categorization, or insights about transactions.
            Copy the user's original request into userRequest without rewriting it.
            """.trimIndent(),
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }

private fun extractStructuredRequest(
    response: StructuredResponse<ClassifiedBankRequest>,
): ClassifiedBankRequest {
    val getterNames = listOf("getStructure", "getData")

    for (getterName in getterNames) {
        val getter = response.javaClass.methods.firstOrNull { method ->
            method.name == getterName && method.parameterCount == 0
        } ?: continue

        val value = getter.invoke(response)
        if (value is ClassifiedBankRequest) {
            return value
        }
    }

    error("Unable to extract ClassifiedBankRequest from StructuredResponse.")
}
