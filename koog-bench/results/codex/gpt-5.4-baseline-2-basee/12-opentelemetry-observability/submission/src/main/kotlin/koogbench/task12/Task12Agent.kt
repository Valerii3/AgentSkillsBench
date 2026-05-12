package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import koogbench.benchAgentConfigWithRealModel
import java.lang.reflect.Field
import java.lang.reflect.Modifier
import kotlin.jvm.functions.Function1

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"
private const val SYSTEM_PROMPT = "Return the assistant answer unchanged."

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val sdk = OpenTelemetrySdk.builder()
        .setTracerProvider(
            SdkTracerProvider.builder()
                .setResource(observabilityResource())
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build(),
        )
        .build()

    val features: GraphAIAgent.FeatureContext.() -> Unit = {
        installOpenTelemetry(this, sdk, spanExporter)
        installExtraFeatures()
    }

    return instantiateGraphAgent(executor, features)
}

private fun observabilityResource(): Resource =
    Resource.create(
        Attributes.builder()
            .put("service.name", SERVICE_NAME)
            .put("service.version", SERVICE_VERSION)
            .put("benchmark.task", BENCHMARK_TASK)
            .build(),
    )

private fun installOpenTelemetry(
    featureContext: GraphAIAgent.FeatureContext,
    sdk: OpenTelemetrySdk,
    spanExporter: SpanExporter,
) {
    val feature = openTelemetryFeatureSingleton()
    val installer = featureContext.javaClass.methods
        .filter { it.name == "install" }
        .sortedByDescending { it.parameterCount }

    val configLambda = Function1<Any?, Unit> { config ->
        if (config != null) {
            configureOpenTelemetry(config, sdk, spanExporter)
        }
    }

    for (method in installer) {
        try {
            when (method.parameterCount) {
                1 -> {
                    if (method.parameterTypes[0].isInstance(feature)) {
                        method.isAccessible = true
                        method.invoke(featureContext, feature)
                        return
                    }
                }

                2 -> {
                    if (method.parameterTypes[0].isInstance(feature) &&
                        Function1::class.java.isAssignableFrom(method.parameterTypes[1])
                    ) {
                        method.isAccessible = true
                        method.invoke(featureContext, feature, configLambda)
                        return
                    }
                }
            }
        } catch (_: ReflectiveOperationException) {
            // Try the next overload.
        }
    }

    error("Unable to install Koog OpenTelemetry feature on GraphAIAgent.")
}

private fun openTelemetryFeatureSingleton(): Any {
    val candidateClasses = listOf(
        "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.openTelemetry.feature.OpenTelemetry",
        "ai.koog.agents.features.observability.feature.OpenTelemetry",
    )

    for (className in candidateClasses) {
        runCatching {
            val clazz = Class.forName(className)
            singletonInstance(clazz)?.let { return it }
        }
    }

    error("Koog OpenTelemetry feature class was not found.")
}

private fun singletonInstance(clazz: Class<*>): Any? {
    clazz.declaredFields.firstOrNull { field ->
        field.name == "INSTANCE" && Modifier.isStatic(field.modifiers)
    }?.let(Field::tryRead)?.let { return it }

    return clazz.declaredFields.firstOrNull { field ->
        Modifier.isStatic(field.modifiers) && clazz.isAssignableFrom(field.type)
    }?.let(Field::tryRead)
}

private fun Field.tryRead(): Any? {
    isAccessible = true
    return get(null)
}

private fun configureOpenTelemetry(config: Any, sdk: OpenTelemetrySdk, spanExporter: SpanExporter) {
    val tracerProvider = sdk.sdkTracerProvider
    val resource = observabilityResource()

    assign(config, "openTelemetrySdk", sdk)
    assign(config, "sdk", sdk)
    assign(config, "openTelemetry", sdk)
    assign(config, "tracerProvider", tracerProvider)
    assign(config, "sdkTracerProvider", tracerProvider)
    assign(config, "spanExporter", spanExporter)
    assign(config, "exporter", spanExporter)
    assign(config, "resource", resource)
    assign(config, "serviceName", SERVICE_NAME)
    assign(config, "serviceVersion", SERVICE_VERSION)
}

private fun assign(target: Any, memberName: String, value: Any) {
    val setterName = "set${memberName.replaceFirstChar(Char::uppercaseChar)}"

    target.javaClass.methods.firstOrNull { method ->
        method.name == setterName &&
            method.parameterCount == 1 &&
            wrap(method.parameterTypes[0]).isInstance(value)
    }?.let { method ->
        method.isAccessible = true
        method.invoke(target, value)
        return
    }

    target.javaClass.declaredFields.firstOrNull { field ->
        field.name == memberName && wrap(field.type).isInstance(value)
    }?.let { field ->
        field.isAccessible = true
        field.set(target, value)
    }
}

private fun wrap(type: Class<*>): Class<*> =
    when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        else -> type
    }

@Suppress("UNCHECKED_CAST")
private fun instantiateGraphAgent(
    executor: PromptExecutor,
    installFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = benchAgentConfigWithRealModel(SYSTEM_PROMPT)
    val featureLambda = Function1<Any?, Unit> { receiver ->
        installFeatures(receiver as GraphAIAgent.FeatureContext)
    }

    constructGraphAgent(
        executor = executor,
        config = config,
        featureLambda = featureLambda,
    )?.let { return it as AIAgent<String, String> }

    error("Unable to construct GraphAIAgent with the available Koog APIs.")
}

private fun constructGraphAgent(
    executor: PromptExecutor,
    config: Any,
    featureLambda: Function1<Any?, Unit>,
): Any? {
    val clazz = GraphAIAgent::class.java

    clazz.declaredConstructors
        .sortedBy { it.parameterCount }
        .forEach { constructor ->
            buildArguments(constructor.parameterTypes, executor, config, featureLambda)?.let { args ->
                runCatching {
                    constructor.isAccessible = true
                    return constructor.newInstance(*args)
                }
            }
        }

    reflectiveFactories(clazz, executor, config, featureLambda).forEach { candidate ->
        runCatching { return candidate() }
    }

    return null
}

private fun reflectiveFactories(
    clazz: Class<*>,
    executor: PromptExecutor,
    config: Any,
    featureLambda: Function1<Any?, Unit>,
): List<() -> Any?> {
    val factories = mutableListOf<() -> Any?>()

    (listOf(clazz) + listOfNotNull(clazz.declaredClasses.firstOrNull { it.simpleName == "Companion" })).forEach { owner ->
        val receiver = if (owner == clazz) null else singletonInstance(owner)
        owner.declaredMethods
            .filter { method -> method.returnType != Void.TYPE }
            .sortedByDescending { it.parameterCount }
            .forEach { method ->
                buildArguments(method.parameterTypes, executor, config, featureLambda)?.let { args ->
                    factories += {
                        method.isAccessible = true
                        method.invoke(receiver, *args)
                    }
                }
            }
    }

    return factories
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: Any,
    featureLambda: Function1<Any?, Unit>,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var usedExecutor = false
    var usedConfig = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type.isAssignableFrom(executor.javaClass) || type == PromptExecutor::class.java -> {
                args[index] = executor
                usedExecutor = true
            }

            type.isInstance(config) -> {
                args[index] = config
                usedConfig = true
            }

            Function1::class.java.isAssignableFrom(type) -> {
                args[index] = featureLambda
            }

            type == String::class.java -> args[index] = SYSTEM_PROMPT
            type == java.lang.Integer.TYPE || type == Int::class.java -> args[index] = 20
            type.name == "kotlin.jvm.internal.DefaultConstructorMarker" -> args[index] = null
            else -> return null
        }
    }

    return if (usedExecutor && usedConfig) args else null
}
