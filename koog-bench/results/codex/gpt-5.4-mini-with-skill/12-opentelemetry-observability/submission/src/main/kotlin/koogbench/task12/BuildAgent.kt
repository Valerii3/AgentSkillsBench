package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import kotlin.jvm.functions.Function1

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("koogbench-task12") {
            system("Return the assistant answer unchanged.")
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 20,
    )

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installOpenTelemetry(spanExporter)
        installExtraFeatures()
    }

    return constructGraphAgent(executor, config, featureBlock)
}

private fun constructGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val constructors = GraphAIAgent::class.java.constructors.sortedByDescending { it.parameterCount }

    for (constructor in constructors) {
        val args = arrayOfNulls<Any?>(constructor.parameterCount)
        var hasExecutor = false
        var hasConfig = false
        var hasFeatureBlock = false

        for ((index, parameterType) in constructor.parameterTypes.withIndex()) {
            when {
                parameterType.isAssignableFrom(executor.javaClass) ||
                    parameterType.name.contains("PromptExecutor") -> {
                    args[index] = executor
                    hasExecutor = true
                }

                parameterType.isAssignableFrom(config.javaClass) ||
                    parameterType.name.contains("AIAgentConfig") -> {
                    args[index] = config
                    hasConfig = true
                }

                Function1::class.java.isAssignableFrom(parameterType) ||
                    parameterType.name.contains("Function") -> {
                    args[index] = featureBlock
                    hasFeatureBlock = true
                }

                else -> {
                    args[index] = defaultConstructorArgument(parameterType)
                }
            }
        }

        if (!hasExecutor || !hasConfig) continue

        try {
            val agent = constructor.newInstance(*args)
            if (!hasFeatureBlock) {
                tryInstallFeaturesLater(agent, featureBlock)
            }
            @Suppress("UNCHECKED_CAST")
            return agent as AIAgent<String, String>
        } catch (_: Throwable) {
            // Try the next overload.
        }
    }

    error("Unable to construct GraphAIAgent with the available constructors")
}

private fun defaultConstructorArgument(parameterType: Class<*>): Any? = when {
    parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
    parameterType == java.lang.Byte.TYPE || parameterType == java.lang.Byte::class.java -> 0.toByte()
    parameterType == java.lang.Short.TYPE || parameterType == java.lang.Short::class.java -> 0.toShort()
    parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> 0
    parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 0L
    parameterType == java.lang.Float.TYPE || parameterType == java.lang.Float::class.java -> 0f
    parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> 0.0
    parameterType == java.lang.Character.TYPE || parameterType == java.lang.Character::class.java -> 0.toChar()
    parameterType.name.contains("DefaultConstructorMarker") -> null
    else -> null
}

private fun tryInstallFeaturesLater(
    agent: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val installMethod = agent.javaClass.methods.firstOrNull { method ->
        method.name in setOf("install", "installFeature", "installFeatures", "withFeatures", "configureFeatures") &&
            method.parameterCount == 1 &&
            Function1::class.java.isAssignableFrom(method.parameterTypes[0])
    } ?: return

    installMethod.invoke(agent, featureBlock)
}

private fun GraphAIAgent.FeatureContext.installOpenTelemetry(spanExporter: SpanExporter) {
    val featureClass = sequenceOf(
        "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.opentelemetry.OpenTelemetry",
    ).mapNotNull { name -> runCatching { Class.forName(name) }.getOrNull() }.firstOrNull()
        ?: return

    val featureInstance = runCatching {
        featureClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
    }.getOrNull()
        ?: runCatching {
            featureClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
        ?: return

    val resource = Resource.create(
        Attributes.builder()
            .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
            .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
            .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
            .build(),
    )

    val spanProcessor = SimpleSpanProcessor.create(spanExporter)
    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(spanProcessor)
        .build()

    val configLambda: (Any) -> Unit = { config ->
        applyConfiguredValue(config, "spanExporter", spanExporter)
        applyConfiguredValue(config, "exporter", spanExporter)
        applyConfiguredValue(config, "spanProcessor", spanProcessor)
        applyConfiguredValue(config, "tracerProvider", tracerProvider)
        applyConfiguredValue(config, "resource", resource)
        applyConfiguredValue(config, "serviceName", SERVICE_NAME)
        applyConfiguredValue(config, "serviceVersion", SERVICE_VERSION)
        applyConfiguredValue(config, "benchmarkTask", BENCHMARK_TASK)
        applyConfiguredValue(
            config,
            "resourceAttributes",
            mapOf(
                "service.name" to SERVICE_NAME,
                "service.version" to SERVICE_VERSION,
                "benchmark.task" to BENCHMARK_TASK,
            ),
        )
        applyConfiguredValue(
            config,
            "attributes",
            mapOf(
                "service.name" to SERVICE_NAME,
                "service.version" to SERVICE_VERSION,
                "benchmark.task" to BENCHMARK_TASK,
            ),
        )
    }

    val installMethod = javaClass.methods.firstOrNull { method ->
        method.name in setOf("install", "installFeature", "installFeatureInternal") &&
            method.parameterCount == 2 &&
            method.parameterTypes[0].isAssignableFrom(featureClass)
    }

    if (installMethod != null) {
        runCatching { installMethod.invoke(this, featureInstance, configLambda) }
            .onSuccess { return }
    }

    val singleArgumentInstall = javaClass.methods.firstOrNull { method ->
        (method.name.contains("telemetry", ignoreCase = true) ||
            method.name in setOf("install", "installFeature", "openTelemetry")) &&
            method.parameterCount == 1 &&
            Function1::class.java.isAssignableFrom(method.parameterTypes[0])
    }

    if (singleArgumentInstall != null) {
        runCatching { singleArgumentInstall.invoke(this, configLambda) }
            .onSuccess { return }
    }

    registerGlobalTelemetry(resource, spanExporter)
}

private fun registerGlobalTelemetry(resource: Resource, spanExporter: SpanExporter) {
    runCatching {
        val tracerProvider = SdkTracerProvider.builder()
            .setResource(resource)
            .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
            .build()

        OpenTelemetrySdk.builder()
            .setTracerProvider(tracerProvider)
            .buildAndRegisterGlobal()
    }
}

private fun applyConfiguredValue(target: Any, name: String, value: Any) {
    val javaClass = target.javaClass
    val candidates = buildList {
        add(name)
        add("set" + name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() })
    }

    for (methodName in candidates) {
        val method = javaClass.methods.firstOrNull { method ->
            method.name == methodName &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(value.javaClass)
        }
        if (method != null) {
            method.invoke(target, value)
            return
        }
    }

    val field = runCatching { javaClass.getDeclaredField(name) }.getOrNull()
    if (field != null && field.type.isAssignableFrom(value.javaClass)) {
        field.isAccessible = true
        field.set(target, value)
    }
}
