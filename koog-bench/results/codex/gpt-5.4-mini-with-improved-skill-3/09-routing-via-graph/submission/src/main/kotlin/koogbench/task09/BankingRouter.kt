package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.onCondition
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.ext.agent.subgraph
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

private val classificationExamples = listOf(
    ClassifiedBankRequest(RequestType.Transfer, "Send \$50 to Alex."),
    ClassifiedBankRequest(RequestType.Analytics, "Summarize my card transactions from this week."),
)

private fun classificationPrompt(userRequest: String): String = """
    You are a banking request classifier.
    Classify the request into exactly one of these types:
    - Transfer: sending money or moving funds
    - Analytics: analyzing, summarizing, or reviewing transactions

    Return the original user request in the userRequest field.
    Request: $userRequest
""".trimIndent()

private fun bankingRouterStrategy() = strategy<String, String>("banking-router") {
    val classify by subgraph<String, ClassifiedBankRequest>("classification") {
        val prepareClassification by node<String, String>("prepare-classification") { request ->
            classificationPrompt(request)
        }
        val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>(
            name = "classify-request",
            examples = classificationExamples,
        )
        val unpackClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
            "unpack-classification",
        ) { result ->
            result.getOrNull()?.structure ?: ClassifiedBankRequest(RequestType.Analytics, "")
        }

        edge(nodeStart forwardTo prepareClassification)
        edge(prepareClassification forwardTo classifyRequest)
        edge(classifyRequest forwardTo unpackClassification)
        edge(unpackClassification forwardTo nodeFinish)
    }

    val transfer by subgraph<ClassifiedBankRequest, String>("transfer") {
        val transferResponse by node<ClassifiedBankRequest, String>("transfer-response") { request ->
            "Transfer branch handled: ${request.userRequest}"
        }

        edge(nodeStart forwardTo transferResponse)
        edge(transferResponse forwardTo nodeFinish)
    }

    val analytics by subgraph<ClassifiedBankRequest, String>("analytics") {
        val analyticsResponse by node<ClassifiedBankRequest, String>("analytics-response") { request ->
            "Analytics branch handled: ${request.userRequest}"
        }

        edge(nodeStart forwardTo analyticsResponse)
        edge(analyticsResponse forwardTo nodeFinish)
    }

    edge(nodeStart forwardTo classify)
    edge(classify forwardTo transfer onCondition { it.requestType == RequestType.Transfer })
    edge(classify forwardTo analytics onCondition { it.requestType == RequestType.Analytics })
    edge(transfer forwardTo nodeFinish)
    edge(analytics forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    strategy = bankingRouterStrategy(),
    maxIterations = 4,
    installFeatures = installExtraFeatures,
)
