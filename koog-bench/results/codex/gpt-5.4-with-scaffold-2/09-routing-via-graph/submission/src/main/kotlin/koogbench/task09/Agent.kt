package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.subgraph
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.onCondition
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

private val classificationSubgraph = strategy<String, ClassifiedBankRequest>("bank-request-classification") {
    val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>()

    edge(nodeStart forwardTo classifyRequest)
    edge(classifyRequest forwardTo nodeFinish)
}

private val transferSubgraph = strategy<ClassifiedBankRequest, String>("transfer-branch") {
    val transferResponse by node<ClassifiedBankRequest, String> { classifiedRequest ->
        "Transfer branch handled: ${classifiedRequest.userRequest}"
    }

    edge(nodeStart forwardTo transferResponse)
    edge(transferResponse forwardTo nodeFinish)
}

private val analyticsSubgraph = strategy<ClassifiedBankRequest, String>("analytics-branch") {
    val analyticsResponse by node<ClassifiedBankRequest, String> { classifiedRequest ->
        "Analytics branch handled: ${classifiedRequest.userRequest}"
    }

    edge(nodeStart forwardTo analyticsResponse)
    edge(analyticsResponse forwardTo nodeFinish)
}

private val routingStrategy = strategy<String, String>("bank-routing-graph") {
    val classifyRequest by subgraph(classificationSubgraph)
    val transferBranch by subgraph(transferSubgraph)
    val analyticsBranch by subgraph(analyticsSubgraph)

    edge(nodeStart forwardTo classifyRequest)
    edge(classifyRequest forwardTo transferBranch onCondition { it.requestType == RequestType.Transfer })
    edge(classifyRequest forwardTo analyticsBranch onCondition { it.requestType == RequestType.Analytics })
    edge(transferBranch forwardTo nodeFinish)
    edge(analyticsBranch forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You are a banking router.
            Classify each incoming banking request into the provided structured schema.
            Use Transfer for sending or moving money.
            Use Analytics for analyzing spending, balances, or transaction history.
            Always copy the full original request into userRequest.
        """.trimIndent(),
        maxIterations = 10,
        strategy = routingStrategy,
    ) {
        installExtraFeatures()
    }
