package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.Attributes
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
    val agentConfig = AIAgentConfig(
        prompt = prompt("task12-opentelemetry-observability") {
            system("You are a helpful assistant.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 1,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
    ) {
        installOpenTelemetry(spanExporter)
        installExtraFeatures()
    }
}

private fun GraphAIAgent.FeatureContext.installOpenTelemetry(spanExporter: SpanExporter) {
    val sdk = OpenTelemetrySdk.builder()
        .setTracerProvider(
            SdkTracerProvider.builder()
                .setResource(
                    Resource.create(
                        Attributes.builder()
                            .put("service.name", SERVICE_NAME)
                            .put("service.version", SERVICE_VERSION)
                            .put("benchmark.task", BENCHMARK_TASK)
                            .build(),
                    ),
                )
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build(),
        )
        .build()

    val feature = loadFeatureSingleton(
        "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.opentelemetry.OpenTelemetry",
    )

    val installMethods = javaClass.methods
        .filter { method -> method.name == "install" && method.parameterTypes.isNotEmpty() }
        .sortedByDescending { method -> method.parameterTypes.size }

    for (method in installMethods) {
        val parameterTypes = method.parameterTypes
        if (!parameterTypes[0].isInstance(feature)) {
            continue
        }

        try {
            when (parameterTypes.size) {
                1 -> {
                    method.invoke(this, feature)
                    return
                }

                2 -> {
                    method.invoke(this, feature, { config: Any? ->
                        if (config != null) {
                            configureOpenTelemetry(config, sdk, spanExporter)
                        }
                        Unit
                    })
                    return
                }
            }
        } catch (_: Throwable) {
            // Try the next overload/signature.
        }
    }

    error("Unable to install Koog OpenTelemetry feature")
}

private fun configureOpenTelemetry(
    config: Any,
    sdk: OpenTelemetrySdk,
    spanExporter: SpanExporter,
) {
    val tracerProvider = sdk.sdkTracerProvider
    val resource = tracerProvider.resource

    val candidates = linkedMapOf(
        "openTelemetry" to sdk,
        "openTelemetrySdk" to sdk,
        "sdk" to sdk,
        "telemetry" to sdk,
        "tracerProvider" to tracerProvider,
        "resource" to resource,
        "spanExporter" to spanExporter,
        "exporter" to spanExporter,
    )

    for ((name, value) in candidates) {
        setMember(config, name, value)
    }
}

private fun setMember(target: Any, name: String, value: Any) {
    target.javaClass.declaredFields
        .firstOrNull { field ->
            field.name == name && field.type.isAssignableFrom(value.javaClass)
        }
        ?.let { field ->
            field.isAccessible = true
            runCatching { field.set(target, value) }
            return
        }

    target.javaClass.methods
        .filter { it.name == name || it.name == "set${name.replaceFirstChar(Char::titlecase)}" }
        .firstOrNull { method ->
            method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(value.javaClass)
        }
        ?.let { method ->
            runCatching { method.invoke(target, value) }
        }
}

private fun loadFeatureSingleton(vararg classNames: String): Any {
    for (className in classNames) {
        runCatching {
            val clazz = Class.forName(className)
            runCatching {
                clazz.getField("INSTANCE").get(null)
            }.getOrElse {
                clazz.getDeclaredConstructor().newInstance()
            }
        }.getOrNull()?.let { return it }
    }

    error("Koog OpenTelemetry feature class not found")
}
