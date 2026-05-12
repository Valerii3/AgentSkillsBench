package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

private val routerStrategy = strategy<String, String>("banking-router") {
    val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>()
    val routeRequest by node<ClassifiedBankRequest, String> { classified ->
        when (classified.requestType) {
            RequestType.Transfer ->
                "Transfer branch handled request: ${classified.userRequest}"
            RequestType.Analytics ->
                "Analytics branch handled request: ${classified.userRequest}"
        }
    }

    edge(nodeStart forwardTo classifyRequest)
    edge(classifyRequest forwardTo routeRequest)
    edge(routeRequest forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt =
            """
            You are a banking router.
            Classify each user request as either Transfer or Analytics.
            Use Transfer for requests about sending, moving, wiring, or paying money.
            Use Analytics for requests about transaction history, trends, summaries, budgets, or spending analysis.
            Return only structured output matching ClassifiedBankRequest.
            Copy the original user request into userRequest.
            """.trimIndent(),
        strategy = routerStrategy,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
