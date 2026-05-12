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
import kotlinx.serialization.json.Json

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

private val classifiedRequestJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
}

private fun extractAssistantText(value: Any?): String? {
    if (value == null) return null
    if (value is CharSequence) return value.toString()

    val contentGetter = value.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 &&
            (method.name == "getContent" || method.name == "getText" || method.name == "getMessage")
    }

    val reflectedText = runCatching { contentGetter?.invoke(value)?.toString() }.getOrNull()
    return reflectedText ?: value.toString()
}

private fun extractClassification(value: Any?): ClassifiedBankRequest? {
    if (value is ClassifiedBankRequest) return value

    val rawText = extractAssistantText(value) ?: return null
    return runCatching {
        classifiedRequestJson.decodeFromString(ClassifiedBankRequest.serializer(), rawText)
    }.getOrNull()
}

private fun routesToTransfer(value: Any?): Boolean =
    extractClassification(value)?.requestType == RequestType.Transfer

private fun routesToAnalytics(value: Any?): Boolean =
    extractClassification(value)?.requestType == RequestType.Analytics

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val routerStrategy = strategy<String, String>("banking router") {
        // Classify the request first, then fan out to exactly one branch.
        val classifyRequest by nodeLLMRequestStructured<ClassifiedBankRequest>()
        val transferReply by nodeLLMRequest()
        val analyticsReply by nodeLLMRequest()

        edge(nodeStart forwardTo classifyRequest)
        edge(classifyRequest forwardTo transferReply onAssistantMessage { routesToTransfer(it) })
        edge(classifyRequest forwardTo analyticsReply onAssistantMessage { routesToAnalytics(it) })
        edge(transferReply forwardTo nodeFinish onAssistantMessage { true })
        edge(analyticsReply forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = routerStrategy,
    ) {
        installExtraFeatures()
    }
}
