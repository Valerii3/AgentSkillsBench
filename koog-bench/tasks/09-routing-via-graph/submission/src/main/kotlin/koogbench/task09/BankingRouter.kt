package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.subgraph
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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routingStrategy = strategy<String, String>("banking-router") {
        val classifyRequest by subgraph<String, ClassifiedBankRequest>("classification") {
            val requestClassifier by nodeLLMRequestStructured<ClassifiedBankRequest>(
                name = "classify-request",
                examples = listOf(
                    ClassifiedBankRequest(RequestType.Transfer, "Please send $250 to Alex tomorrow."),
                    ClassifiedBankRequest(RequestType.Analytics, "Show me which categories I spent the most on last month."),
                ),
            )

            val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
                name = "unwrap-classification",
            ) { result ->
                val structured = result.getOrThrow().structure
                structured.copy(userRequest = agentInput as? String ?: structured.userRequest)
            }

            edge(nodeStart forwardTo requestClassifier)
            edge(requestClassifier forwardTo unwrapClassification)
            edge(unwrapClassification forwardTo nodeFinish)
        }

        val transferBranch by subgraph<ClassifiedBankRequest, String>("transfer-branch") {
            val handleTransfer by node<ClassifiedBankRequest, String>(name = "handle-transfer") { request ->
                "Transfer branch handled your request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo handleTransfer)
            edge(handleTransfer forwardTo nodeFinish)
        }

        val analyticsBranch by subgraph<ClassifiedBankRequest, String>("analytics-branch") {
            val handleAnalytics by node<ClassifiedBankRequest, String>(name = "handle-analytics") { request ->
                "Analytics branch handled your request: ${request.userRequest}"
            }

            edge(nodeStart forwardTo handleAnalytics)
            edge(handleAnalytics forwardTo nodeFinish)
        }

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
        edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
        edge(transferBranch forwardTo nodeFinish)
        edge(analyticsBranch forwardTo nodeFinish)
    }

    return AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routingStrategy,
        systemPrompt = """
            You are a banking request router.
            Classify the user's request as either Transfer or Analytics.
            Preserve the original request text in the structured response.
        """.trimIndent(),
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
