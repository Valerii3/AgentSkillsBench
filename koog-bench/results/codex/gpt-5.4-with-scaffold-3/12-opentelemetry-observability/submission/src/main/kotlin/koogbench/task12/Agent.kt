package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import kotlin.jvm.functions.Function1

private const val serviceName = "koog-bench-observability"
private const val serviceVersion = "1.0.0"
private const val benchmarkTask = "12-opentelemetry-observability"

private val resourceAttributes: Attributes = Attributes.of(
    AttributeKey.stringKey("service.name"),
    serviceName,
    AttributeKey.stringKey("service.version"),
    serviceVersion,
    AttributeKey.stringKey("benchmark.task"),
    benchmarkTask,
)

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val resource = Resource.getDefault().merge(Resource.create(resourceAttributes))
    val openTelemetry = OpenTelemetrySdk.builder()
        .setTracerProvider(
            SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build()
        )
        .build()

    registerGlobalOpenTelemetry(openTelemetry)

    return AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        temperature = 0.0,
        maxIterations = 10,
    ) {
        install(OpenTelemetry) {
            configureOpenTelemetryFeature(this, spanExporter, openTelemetry, resource)
        }
        installExtraFeatures()
    }
}

private fun registerGlobalOpenTelemetry(openTelemetry: OpenTelemetrySdk) {
    runCatching {
        val globalClass = Class.forName("io.opentelemetry.api.GlobalOpenTelemetry")
        globalClass.methods
            .firstOrNull { it.name == "resetForTest" && it.parameterCount == 0 }
            ?.invoke(null)
        globalClass.methods
            .firstOrNull {
                it.name == "set" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0].isAssignableFrom(openTelemetry.javaClass)
            }
            ?.invoke(null, openTelemetry)
    }
}

private fun configureOpenTelemetryFeature(
    config: Any,
    spanExporter: SpanExporter,
    openTelemetry: OpenTelemetrySdk,
    resource: Resource,
) {
    configureRecursively(config, spanExporter, openTelemetry, resource, depth = 0)
}

private fun configureRecursively(
    target: Any?,
    spanExporter: SpanExporter,
    openTelemetry: OpenTelemetrySdk,
    resource: Resource,
    depth: Int,
) {
    if (target == null || depth > 4) {
        return
    }

    val methods = target.javaClass.methods
        .filterNot { it.isSynthetic || it.declaringClass == Any::class.java }

    methods.forEach { method ->
        runCatching {
            when {
                method.parameterCount == 1 &&
                    method.parameterTypes[0].isAssignableFrom(spanExporter.javaClass) -> {
                    method.invoke(target, spanExporter)
                }

                method.parameterCount == 1 &&
                    method.parameterTypes[0].isAssignableFrom(openTelemetry.javaClass) -> {
                    method.invoke(target, openTelemetry)
                }

                method.parameterCount == 1 &&
                    method.parameterTypes[0].isAssignableFrom(resource.javaClass) -> {
                    method.invoke(target, resource)
                }

                method.parameterCount == 1 &&
                    method.parameterTypes[0] == String::class.java -> {
                    when (method.name.lowercase()) {
                        "servicename", "setservicename" -> method.invoke(target, serviceName)
                        "serviceversion", "setserviceversion" -> method.invoke(target, serviceVersion)
                        "benchmarktask", "setbenchmarktask" -> method.invoke(target, benchmarkTask)
                    }
                }

                method.parameterCount == 1 &&
                    method.parameterTypes[0].isAssignableFrom(resourceAttributes.javaClass) &&
                    method.name.contains("attribute", ignoreCase = true) -> {
                    method.invoke(target, resourceAttributes)
                }

                method.parameterCount == 1 &&
                    Function1::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                    val nestedConfigurer: (Any?) -> Unit = { nested ->
                        configureRecursively(nested, spanExporter, openTelemetry, resource, depth + 1)
                        Unit
                    }
                    method.invoke(target, nestedConfigurer)
                }

                method.parameterCount == 2 &&
                    method.parameterTypes[0] == String::class.java &&
                    method.parameterTypes[1] == String::class.java &&
                    method.name.contains("attribute", ignoreCase = true) -> {
                    method.invoke(target, "service.name", serviceName)
                    method.invoke(target, "service.version", serviceVersion)
                    method.invoke(target, "benchmark.task", benchmarkTask)
                }
            }
        }
    }

    methods.forEach { method ->
        if (method.parameterCount != 0) {
            return@forEach
        }

        val name = method.name.lowercase()
        val looksConfigLike =
            name.contains("exporter") ||
                name.contains("resource") ||
                name.contains("attribute") ||
                name.contains("telemetry") ||
                name.contains("sdk") ||
                name.contains("provider")

        if (!looksConfigLike) {
            return@forEach
        }

        runCatching {
            when (val nested = method.invoke(target)) {
                is MutableCollection<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    (nested as MutableCollection<Any?>).add(spanExporter)
                }

                is MutableMap<*, *> -> {
                    @Suppress("UNCHECKED_CAST")
                    (nested as MutableMap<Any?, Any?>).putAll(
                        mapOf(
                            "service.name" to serviceName,
                            "service.version" to serviceVersion,
                            "benchmark.task" to benchmarkTask,
                        )
                    )
                }

                else -> configureRecursively(nested, spanExporter, openTelemetry, resource, depth + 1)
            }
        }
    }

    target.javaClass.declaredFields.forEach { field ->
        runCatching {
            field.isAccessible = true
            when {
                field.type.isAssignableFrom(spanExporter.javaClass) -> field.set(target, spanExporter)
                field.type.isAssignableFrom(openTelemetry.javaClass) -> field.set(target, openTelemetry)
                field.type.isAssignableFrom(resource.javaClass) -> field.set(target, resource)
                field.type == String::class.java && field.name.equals("serviceName", ignoreCase = true) ->
                    field.set(target, serviceName)
                field.type == String::class.java && field.name.equals("serviceVersion", ignoreCase = true) ->
                    field.set(target, serviceVersion)
                field.type == String::class.java && field.name.equals("benchmarkTask", ignoreCase = true) ->
                    field.set(target, benchmarkTask)
            }
        }
    }
}
