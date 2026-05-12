package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.GlobalOpenTelemetry
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val telemetryBundle = TelemetryBundle.create(spanExporter)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a helpful assistant.",
    ) {
        installOpenTelemetryFeature(telemetryBundle)
        installExtraFeatures()
    }
}

private data class TelemetryBundle(
    val spanExporter: SpanExporter,
    val resource: Resource,
    val tracerProvider: SdkTracerProvider,
    val openTelemetrySdk: OpenTelemetrySdk,
) {
    companion object {
        fun create(spanExporter: SpanExporter): TelemetryBundle {
            val resource = Resource.getDefault().merge(
                Resource.builder()
                    .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
                    .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
                    .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
                    .build(),
            )

            val tracerProvider = SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build()

            val openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .build()

            return TelemetryBundle(
                spanExporter = spanExporter,
                resource = resource,
                tracerProvider = tracerProvider,
                openTelemetrySdk = openTelemetrySdk,
            )
        }
    }
}

private fun GraphAIAgent.FeatureContext.installOpenTelemetryFeature(
    telemetryBundle: TelemetryBundle,
) {
    runCatching {
        GlobalOpenTelemetry.set(telemetryBundle.openTelemetrySdk)
    }

    val feature = OPEN_TELEMETRY_FEATURE_CLASSES
        .asSequence()
        .mapNotNull(::loadKotlinObject)
        .firstOrNull()
        ?: return

    val installMethod = this::class.java.methods.firstOrNull { method ->
        method.name == "install" &&
            method.parameterTypes.size == 2 &&
            Function1::class.java.isAssignableFrom(method.parameterTypes[1])
    } ?: return

    val configLambda: (Any?) -> Unit = { config ->
        configureOpenTelemetry(config, telemetryBundle)
    }

    runCatching {
        installMethod.invoke(this, feature, configLambda)
    }
}

private fun configureOpenTelemetry(config: Any?, telemetryBundle: TelemetryBundle) {
    if (config == null) return

    tryAssign(config, "openTelemetry", telemetryBundle.openTelemetrySdk)
    tryAssign(config, "openTelemetrySdk", telemetryBundle.openTelemetrySdk)
    tryAssign(config, "sdk", telemetryBundle.openTelemetrySdk)
    tryAssign(config, "telemetry", telemetryBundle.openTelemetrySdk)

    tryAssign(config, "tracerProvider", telemetryBundle.tracerProvider)
    tryAssign(config, "sdkTracerProvider", telemetryBundle.tracerProvider)
    tryAssign(config, "spanExporter", telemetryBundle.spanExporter)
    tryAssign(config, "exporter", telemetryBundle.spanExporter)

    tryAssign(config, "resource", telemetryBundle.resource)

    tryAssign(config, "serviceName", SERVICE_NAME)
    tryAssign(config, "serviceVersion", SERVICE_VERSION)
    tryAssign(config, "benchmarkTask", BENCHMARK_TASK)
    tryAssign(config, "taskId", BENCHMARK_TASK)

    invokeIfPresent(config, "resourceAttribute", "service.name", SERVICE_NAME)
    invokeIfPresent(config, "resourceAttribute", "service.version", SERVICE_VERSION)
    invokeIfPresent(config, "resourceAttribute", "benchmark.task", BENCHMARK_TASK)
    invokeIfPresent(config, "addResourceAttribute", "service.name", SERVICE_NAME)
    invokeIfPresent(config, "addResourceAttribute", "service.version", SERVICE_VERSION)
    invokeIfPresent(config, "addResourceAttribute", "benchmark.task", BENCHMARK_TASK)
    invokeIfPresent(config, "putResourceAttribute", "service.name", SERVICE_NAME)
    invokeIfPresent(config, "putResourceAttribute", "service.version", SERVICE_VERSION)
    invokeIfPresent(config, "putResourceAttribute", "benchmark.task", BENCHMARK_TASK)
    invokeIfPresent(config, "attribute", "service.name", SERVICE_NAME)
    invokeIfPresent(config, "attribute", "service.version", SERVICE_VERSION)
    invokeIfPresent(config, "attribute", "benchmark.task", BENCHMARK_TASK)
}

private fun tryAssign(target: Any, propertyName: String, value: Any) {
    val setterName = "set" + propertyName.replaceFirstChar { it.uppercase() }

    val setter = target::class.java.methods.firstOrNull { method ->
        method.name == setterName &&
            method.parameterTypes.size == 1 &&
            method.parameterTypes[0].isAssignableFrom(value::class.java)
    }

    if (setter != null) {
        runCatching { setter.invoke(target, value) }
        return
    }

    val field = runCatching { target::class.java.getDeclaredField(propertyName) }.getOrNull()
    if (field != null && field.type.isAssignableFrom(value::class.java)) {
        runCatching {
            field.isAccessible = true
            field.set(target, value)
        }
    }
}

private fun invokeIfPresent(target: Any, methodName: String, vararg args: Any) {
    val method = target::class.java.methods.firstOrNull { candidate ->
        candidate.name == methodName &&
            candidate.parameterTypes.size == args.size &&
            candidate.parameterTypes.zip(args.asList()).all { (parameterType, arg) ->
                parameterType.isAssignableFrom(arg::class.java)
            }
    } ?: return

    runCatching {
        method.invoke(target, *args)
    }
}

private fun loadKotlinObject(className: String): Any? {
    val javaClass = runCatching { Class.forName(className) }.getOrNull() ?: return null

    val instance = runCatching { javaClass.getField("INSTANCE").get(null) }.getOrNull()
    if (instance != null) return instance

    val kotlinClass = runCatching { javaClass.kotlin }.getOrNull() ?: return null
    return kotlinClass.objectInstance
}

private val OPEN_TELEMETRY_FEATURE_CLASSES = listOf(
    "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
    "ai.koog.agents.features.openTelemetry.feature.OpenTelemetry",
    "ai.koog.agents.features.otel.feature.OpenTelemetry",
)
