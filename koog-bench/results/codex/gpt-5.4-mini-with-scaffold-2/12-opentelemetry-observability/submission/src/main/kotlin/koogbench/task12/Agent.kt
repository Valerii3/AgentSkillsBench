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

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

private val agentStrategy = strategy<String, String>("koog-bench-observability") {
    val request by nodeLLMRequest()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onAssistantMessage { true })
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
        @Suppress("UNCHECKED_CAST")
        val extraFeatures = installExtraFeatures as (Any) -> Unit
        extraFeatures(this)
    }

private fun configureOpenTelemetry(config: Any, spanExporter: SpanExporter) {
    val resourceAttributes = Attributes.builder()
        .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
        .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
        .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
        .build()
    val resource = Resource.create(resourceAttributes)

    invokeSingleArgumentMethod(
        target = config,
        methodNames = listOf(
            "addSpanExporter",
            "addExporter",
            "setSpanExporter",
            "setExporter",
            "spanExporter",
            "exporter",
        ),
        argument = spanExporter,
    )

    invokeSingleArgumentMethod(
        target = config,
        methodNames = listOf(
            "serviceName",
            "setServiceName",
        ),
        argument = SERVICE_NAME,
    )

    invokeSingleArgumentMethod(
        target = config,
        methodNames = listOf(
            "serviceVersion",
            "setServiceVersion",
        ),
        argument = SERVICE_VERSION,
    )

    invokeTwoStringArgumentMethod(
        target = config,
        methodNames = listOf(
            "attribute",
            "addAttribute",
            "putAttribute",
            "resourceAttribute",
            "setAttribute",
        ),
        first = "benchmark.task",
        second = BENCHMARK_TASK,
    )

    invokeSingleArgumentMethod(
        target = config,
        methodNames = listOf(
            "resource",
            "setResource",
            "addResource",
            "withResource",
        ),
        argument = resource,
    )

    invokeSingleArgumentMethod(
        target = config,
        methodNames = listOf(
            "resourceAttributes",
            "setResourceAttributes",
            "attributes",
            "addAttributes",
        ),
        argument = resourceAttributes,
    )
}

private fun invokeSingleArgumentMethod(
    target: Any,
    methodNames: List<String>,
    argument: Any,
) {
    val method = target.javaClass.methods.firstOrNull { candidate ->
        candidate.name in methodNames &&
            candidate.parameterTypes.size == 1 &&
            candidate.parameterTypes[0].isAssignableFrom(argument.javaClass)
    } ?: return

    method.invoke(target, argument)
}

private fun invokeTwoStringArgumentMethod(
    target: Any,
    methodNames: List<String>,
    first: String,
    second: String,
) {
    val method = target.javaClass.methods.firstOrNull { candidate ->
        candidate.name in methodNames &&
            candidate.parameterTypes.size == 2 &&
            candidate.parameterTypes[0] == String::class.java &&
            candidate.parameterTypes[1] == String::class.java
    } ?: return

    method.invoke(target, first, second)
}
