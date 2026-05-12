package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.api.OpenTelemetry as OTelApi
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.lang.reflect.Method

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        temperature = 0.0,
        maxIterations = 1,
    ) {
        install(OpenTelemetry) {
            configureOpenTelemetryFeature(this, spanExporter)
        }
        installExtraFeatures()
    }

private fun configureOpenTelemetryFeature(config: Any, spanExporter: SpanExporter) {
    val resource = Resource.getDefault().merge(
        Resource.create(
            Attributes.builder()
                .put("service.name", SERVICE_NAME)
                .put("service.version", SERVICE_VERSION)
                .put("benchmark.task", BENCHMARK_TASK)
                .build()
        )
    )
    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .build()
    val openTelemetry = OpenTelemetrySdk.builder()
        .setTracerProvider(tracerProvider)
        .build()

    var configured = false

    configured = configureWithDirectMethods(config, spanExporter, resource, tracerProvider, openTelemetry) || configured
    configured = configureWithBuilderMethods(config, spanExporter, resource, tracerProvider) || configured
    configured = configureWithFields(config, spanExporter, resource, tracerProvider, openTelemetry) || configured

    require(configured) {
        "Unable to configure Koog OpenTelemetry feature with the supplied exporter."
    }
}

private fun configureWithDirectMethods(
    config: Any,
    spanExporter: SpanExporter,
    resource: Resource,
    tracerProvider: SdkTracerProvider,
    openTelemetry: OTelApi,
): Boolean {
    var configured = false

    allMethods(config.javaClass).forEach { method ->
        configured = when {
            method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(spanExporter.javaClass) -> {
                invoke(config, method, spanExporter) || configured
            }

            method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(resource.javaClass) -> {
                invoke(config, method, resource) || configured
            }

            method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(tracerProvider.javaClass) -> {
                invoke(config, method, tracerProvider) || configured
            }

            method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(openTelemetry.javaClass) -> {
                invoke(config, method, openTelemetry) || configured
            }

            method.parameterCount == 1 &&
                method.name.contains("attribute", ignoreCase = true) &&
                Map::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                invoke(
                    config,
                    method,
                    mapOf(
                        "service.name" to SERVICE_NAME,
                        "service.version" to SERVICE_VERSION,
                        "benchmark.task" to BENCHMARK_TASK,
                    )
                ) || configured
            }

            method.parameterCount == 2 &&
                method.name.contains("attribute", ignoreCase = true) &&
                method.parameterTypes[0] == String::class.java &&
                method.parameterTypes[1] == String::class.java -> {
                invoke(config, method, "service.name", SERVICE_NAME) &&
                    invoke(config, method, "service.version", SERVICE_VERSION) &&
                    invoke(config, method, "benchmark.task", BENCHMARK_TASK) || configured
            }

            else -> configured
        }
    }

    return configured
}

private fun configureWithBuilderMethods(
    config: Any,
    spanExporter: SpanExporter,
    resource: Resource,
    tracerProvider: SdkTracerProvider,
): Boolean {
    var configured = false

    allMethods(config.javaClass).forEach { method ->
        if (method.parameterCount != 1) {
            return@forEach
        }

        val parameterType = method.parameterTypes[0]
        if (!parameterType.name.startsWith("kotlin.jvm.functions.Function")) {
            return@forEach
        }

        configured = when {
            method.name.contains("tracer", ignoreCase = true) ||
                method.name.contains("sdk", ignoreCase = true) -> {
                invoke(config, method) { builder ->
                    configureTracerProviderBuilder(builder, spanExporter, resource)
                } || configured
            }

            method.name.contains("resource", ignoreCase = true) -> {
                invoke(config, method) { builder ->
                    configureResourceBuilder(builder, resource)
                } || configured
            }

            method.name.contains("openTelemetry", ignoreCase = true) ||
                method.name.contains("otel", ignoreCase = true) -> {
                invoke(config, method) { builder ->
                    configureOpenTelemetryBuilder(builder, tracerProvider)
                } || configured
            }

            else -> configured
        }
    }

    return configured
}

private fun configureWithFields(
    config: Any,
    spanExporter: SpanExporter,
    resource: Resource,
    tracerProvider: SdkTracerProvider,
    openTelemetry: OTelApi,
): Boolean {
    var configured = false

    var current: Class<*>? = config.javaClass
    while (current != null && current != Any::class.java) {
        current.declaredFields.forEach { field ->
            field.isAccessible = true
            when {
                field.name.contains("exporter", ignoreCase = true) &&
                    field.type.isAssignableFrom(spanExporter.javaClass) -> {
                    field.set(config, spanExporter)
                    configured = true
                }

                field.name.contains("resource", ignoreCase = true) &&
                    field.type.isAssignableFrom(resource.javaClass) -> {
                    field.set(config, resource)
                    configured = true
                }

                field.name.contains("tracer", ignoreCase = true) &&
                    field.type.isAssignableFrom(tracerProvider.javaClass) -> {
                    field.set(config, tracerProvider)
                    configured = true
                }

                (
                    field.name.contains("openTelemetry", ignoreCase = true) ||
                        field.name.contains("otel", ignoreCase = true)
                    ) &&
                    field.type.isAssignableFrom(openTelemetry.javaClass) -> {
                    field.set(config, openTelemetry)
                    configured = true
                }
            }
        }
        current = current.superclass
    }

    return configured
}

private fun configureTracerProviderBuilder(builder: Any?, spanExporter: SpanExporter, resource: Resource) {
    if (builder == null) return

    val methods = allMethods(builder.javaClass)
    methods.firstOrNull {
        it.name == "setResource" &&
            it.parameterCount == 1 &&
            it.parameterTypes[0].isAssignableFrom(resource.javaClass)
    }?.let { invoke(builder, it, resource) }

    val processor = SimpleSpanProcessor.create(spanExporter)
    methods.firstOrNull {
        it.name == "addSpanProcessor" &&
            it.parameterCount == 1 &&
            it.parameterTypes[0].isAssignableFrom(processor.javaClass)
    }?.let { invoke(builder, it, processor) }
}

private fun configureResourceBuilder(builder: Any?, resource: Resource) {
    if (builder == null) return

    val methods = allMethods(builder.javaClass)
    methods.firstOrNull {
        it.name == "put" &&
            it.parameterCount == 2 &&
            it.parameterTypes[0] == String::class.java &&
            it.parameterTypes[1] == String::class.java
    }?.let { method ->
        invoke(builder, method, "service.name", SERVICE_NAME)
        invoke(builder, method, "service.version", SERVICE_VERSION)
        invoke(builder, method, "benchmark.task", BENCHMARK_TASK)
    }

    methods.firstOrNull {
        it.name == "merge" &&
            it.parameterCount == 1 &&
            it.parameterTypes[0].isAssignableFrom(resource.javaClass)
    }?.let { invoke(builder, it, resource) }
}

private fun configureOpenTelemetryBuilder(builder: Any?, tracerProvider: SdkTracerProvider) {
    if (builder == null) return

    allMethods(builder.javaClass).firstOrNull {
        it.name == "setTracerProvider" &&
            it.parameterCount == 1 &&
            it.parameterTypes[0].isAssignableFrom(tracerProvider.javaClass)
    }?.let { invoke(builder, it, tracerProvider) }
}

private fun allMethods(type: Class<*>): List<Method> {
    val methods = linkedSetOf<Method>()
    var current: Class<*>? = type
    while (current != null && current != Any::class.java) {
        current.declaredMethods.forEach(methods::add)
        current = current.superclass
    }
    return methods.toList()
}

private fun invoke(target: Any, method: Method, vararg args: Any?): Boolean =
    runCatching {
        method.isAccessible = true
        method.invoke(target, *args)
    }.isSuccess

private fun invoke(target: Any, method: Method, block: (Any?) -> Unit): Boolean =
    runCatching {
        method.isAccessible = true
        method.invoke(target, { receiver: Any? ->
            block(receiver)
            Unit
        })
    }.isSuccess
