package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMRequestStructured
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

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
    val routingStrategy = strategy<String, String>("bank routing") {
        // The classifier runs first and produces a structured route decision.
        val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>()
        val transferBranch by nodeLLMRequest()
        val analyticsBranch by nodeLLMRequest()

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferBranch onAssistantMessage { it.contains("Transfer") })
        edge(classifyRequest forwardTo analyticsBranch onAssistantMessage { it.contains("Analytics") })
        edge(transferBranch forwardTo nodeFinish onAssistantMessage { true })
        edge(analyticsBranch forwardTo nodeFinish onAssistantMessage { true })
    }

    return GraphAIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = routingStrategy,
        installExtraFeatures = installExtraFeatures,
    )
}
