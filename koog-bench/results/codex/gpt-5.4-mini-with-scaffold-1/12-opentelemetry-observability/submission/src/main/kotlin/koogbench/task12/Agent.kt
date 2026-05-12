package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.lang.reflect.Method

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

private val agentStrategy = strategy<String, String>("task12 strategy") {
    val nodeSendInput by nodeLLMRequest()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = agentStrategy,
    ) {
        install(OpenTelemetry) {
            configureOpenTelemetry(this, spanExporter)
        }

        installExtraFeatures()
    }

private fun configureOpenTelemetry(featureConfig: Any, spanExporter: SpanExporter) {
    val attributes = Attributes.builder()
        .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
        .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
        .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
        .build()
    val resource = Resource.create(attributes)
    val metadata = mapOf(
        "service.name" to SERVICE_NAME,
        "service.version" to SERVICE_VERSION,
        "benchmark.task" to BENCHMARK_TASK,
    )

    invokeSingleArgumentMethod(featureConfig, spanExporter, "export")
    invokeSingleArgumentMethod(featureConfig, spanExporter, "span")
    invokeSingleArgumentMethod(featureConfig, resource, "resource")
    invokeSingleArgumentMethod(featureConfig, attributes, "attribute")
    invokeSingleArgumentMethod(featureConfig, metadata, "resource")
    invokeSingleArgumentMethod(featureConfig, metadata, "attribute")

    invokeServiceSetter(featureConfig, "serviceName", SERVICE_NAME)
    invokeServiceSetter(featureConfig, "serviceVersion", SERVICE_VERSION)
    invokeServiceSetter(featureConfig, "benchmarkTask", BENCHMARK_TASK)

    invokeAttributeSetter(featureConfig, "service.name", SERVICE_NAME)
    invokeAttributeSetter(featureConfig, "service.version", SERVICE_VERSION)
    invokeAttributeSetter(featureConfig, "benchmark.task", BENCHMARK_TASK)
}

private fun invokeSingleArgumentMethod(target: Any, argument: Any, nameHint: String) {
    target::class.java.methods
        .asSequence()
        .filter { it.name.contains(nameHint, ignoreCase = true) }
        .filter { it.parameterCount == 1 }
        .filter { parameterAccepts(it, argument) }
        .firstOrNull()
        ?.let { invoke(target, it, argument) }
}

private fun invokeServiceSetter(target: Any, methodName: String, value: String) {
    target::class.java.methods
        .asSequence()
        .filter { it.name.contains(methodName, ignoreCase = true) }
        .filter { it.parameterCount == 1 }
        .filter { it.parameterTypes[0] == String::class.java }
        .firstOrNull()
        ?.let { invoke(target, it, value) }
}

private fun invokeAttributeSetter(target: Any, key: String, value: String) {
    target::class.java.methods
        .asSequence()
        .filter { it.parameterCount == 2 }
        .filter { parameterTypesAreStringPair(it) }
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("attribute") || name.contains("resource") || name.contains("service")
        }
        .firstOrNull()
        ?.let { invoke(target, it, key, value) }
}

private fun parameterAccepts(method: Method, argument: Any): Boolean {
    val parameterType = method.parameterTypes.single()
    return parameterType.isAssignableFrom(argument.javaClass)
}

private fun parameterTypesAreStringPair(method: Method): Boolean =
    method.parameterTypes[0] == String::class.java && method.parameterTypes[1] == String::class.java

private fun invoke(target: Any, method: Method, vararg args: Any?) {
    method.isAccessible = true
    method.invoke(target, *args)
}
