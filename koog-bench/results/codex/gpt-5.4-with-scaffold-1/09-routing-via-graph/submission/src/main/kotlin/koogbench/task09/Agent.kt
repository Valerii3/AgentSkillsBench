package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.entity.AIAgentGraphStrategy
import ai.koog.agents.core.agent.entity.createStorageKey
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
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
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task09-banking-router") {
            system(
                """
                You are a banking request classifier.
                Classify each request into exactly one requestType:
                - Transfer: sending money, paying someone, wiring funds, or moving money.
                - Analytics: analyzing, reviewing, summarizing, explaining, or inspecting transactions or spending.

                Return structured output only.
                Copy the user's request verbatim into userRequest.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 12,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = bankingRouterStrategy(),
        installFeatures = installExtraFeatures,
    )
}

private fun bankingRouterStrategy(): AIAgentGraphStrategy<String, String> = strategy("banking-router") {
    val originalRequestKey = createStorageKey<String>("original-request")

    val classificationSubgraph by subgraph<String, ClassifiedBankRequest>("classification-subgraph") {
        val rememberRequest by node<String, String>("rememberRequest") { request ->
            storage.set(originalRequestKey, request)
            request
        }
        val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>("classifyRequest")
        val unwrapClassification by node<Result<StructuredResponse<ClassifiedBankRequest>>, ClassifiedBankRequest>(
            "unwrapClassification"
        ) { result ->
            result.getOrThrow().data.copy(userRequest = storage.getValue(originalRequestKey))
        }

        nodeStart then rememberRequest then classifyRequest then unwrapClassification then nodeFinish
    }

    val transferSubgraph by subgraph<ClassifiedBankRequest, String>("transfer-subgraph") {
        val transferResponse by node<ClassifiedBankRequest, String>("transferResponse") { classified ->
            "Transfer branch handled request: ${classified.userRequest}"
        }

        nodeStart then transferResponse then nodeFinish
    }

    val analyticsSubgraph by subgraph<ClassifiedBankRequest, String>("analytics-subgraph") {
        val analyticsResponse by node<ClassifiedBankRequest, String>("analyticsResponse") { classified ->
            "Analytics branch handled request: ${classified.userRequest}"
        }

        nodeStart then analyticsResponse then nodeFinish
    }

    nodeStart then classificationSubgraph

    edge(classificationSubgraph forwardTo transferSubgraph onCondition { it.requestType == RequestType.Transfer })
    edge(classificationSubgraph forwardTo analyticsSubgraph onCondition { it.requestType == RequestType.Analytics })

    transferSubgraph then nodeFinish
    analyticsSubgraph then nodeFinish
}
