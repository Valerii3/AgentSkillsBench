package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val resource = Resource.create(
        Attributes.of(
            AttributeKey.stringKey("service.name"), SERVICE_NAME,
            AttributeKey.stringKey("service.version"), SERVICE_VERSION,
            AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK,
        ),
    )

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installOpenTelemetryFeature(spanExporter, resource)
    }

    return createGraphAgent(executor, spanExporter, resource, featureInstaller)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    resource: Resource,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val candidates = buildList {
        val clazz = GraphAIAgent::class.java
        val companion = clazz.declaredFields
            .firstOrNull { it.name == "Companion" }
            ?.apply { isAccessible = true }
            ?.get(null)

        if (companion != null) {
            addAll(companion.javaClass.declaredMethods.map { MethodTarget(companion, it) })
        }

        addAll(clazz.declaredMethods.filter { Modifier.isStatic(it.modifiers) }.map { MethodTarget(null, it) })
        addAll(clazz.constructors.map { ConstructorTarget(it) })
    }

    val ordered = candidates.sortedByDescending { it.score }
    for (candidate in ordered) {
        candidate.tryInvoke(executor, spanExporter, resource, featureInstaller)?.let {
            @Suppress("UNCHECKED_CAST")
            return it as AIAgent<String, String>
        }
    }

    error("Unable to construct a GraphAIAgent with the available runtime API")
}

private sealed interface FactoryTarget {
    val score: Int
    fun tryInvoke(
        executor: PromptExecutor,
        spanExporter: SpanExporter,
        resource: Resource,
        featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any?
}

private data class MethodTarget(
    private val receiver: Any?,
    private val method: Method,
) : FactoryTarget {
    override val score: Int = methodFactoryScore(method)

    override fun tryInvoke(
        executor: PromptExecutor,
        spanExporter: SpanExporter,
        resource: Resource,
        featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        if (!matchesFactory(method)) return null

        method.isAccessible = true
        val args = buildInvocationArgs(method.parameterTypes, executor, spanExporter, resource) ?: return null
        return runCatching { method.invoke(receiver, *args) }.getOrNull()
    }
}

private data class ConstructorTarget(
    private val constructor: Constructor<*>,
) : FactoryTarget {
    override val score: Int = methodFactoryScore(constructor)

    override fun tryInvoke(
        executor: PromptExecutor,
        spanExporter: SpanExporter,
        resource: Resource,
        featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        if (!matchesFactory(constructor)) return null

        constructor.isAccessible = true
        val args = buildInvocationArgs(constructor.parameterTypes, executor, spanExporter, resource) ?: return null
        return runCatching { constructor.newInstance(*args) }.getOrNull()
    }
}

private fun methodFactoryScore(executable: java.lang.reflect.Executable): Int {
    val params = executable.parameterTypes
    var score = 0
    if (params.any { PromptExecutor::class.java.isAssignableFrom(it) }) score += 10
    if (params.any { isFunctionType(it) }) score += 5
    if (params.size == 1) score += 2
    if (params.size == 2) score += 1
    return score
}

private fun matchesFactory(executable: java.lang.reflect.Executable): Boolean {
    val returnType = when (executable) {
        is Method -> executable.returnType
        is Constructor<*> -> executable.declaringClass
        else -> return false
    }
    if (!AIAgent::class.java.isAssignableFrom(returnType)) return false

    val params = executable.parameterTypes
    return params.any { PromptExecutor::class.java.isAssignableFrom(it) }
}

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    resource: Resource,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()

    val configFunction: Any.() -> Unit = {
        configureOpenTelemetryReceiver(this, spanExporter, resource)
    }

    val forward = parameterTypes.mapNotNull { parameterType ->
        when {
            PromptExecutor::class.java.isAssignableFrom(parameterType) -> executor
            isFunctionType(parameterType) -> configFunction
            else -> null
        }
    }

    if (forward.size == parameterTypes.size) return forward.toTypedArray()

    if (parameterTypes.size == 2) {
        val reversed = parameterTypes.mapNotNull { parameterType ->
            when {
                isFunctionType(parameterType) -> configFunction
                PromptExecutor::class.java.isAssignableFrom(parameterType) -> executor
                else -> null
            }
        }
        if (reversed.size == parameterTypes.size) return reversed.toTypedArray()
    }

    if (parameterTypes.size == 1 && PromptExecutor::class.java.isAssignableFrom(parameterTypes[0])) {
        return arrayOf<Any?>(executor)
    }

    return null
}

private fun isFunctionType(type: Class<*>): Boolean =
    kotlin.jvm.functions.Function1::class.java.isAssignableFrom(type)

private fun installOpenTelemetryFeature(
    context: GraphAIAgent.FeatureContext,
    spanExporter: SpanExporter,
    resource: Resource,
) {
    val configFunction: Any.() -> Unit = {
        configureOpenTelemetryReceiver(this, spanExporter, resource)
    }

    // Try dedicated OpenTelemetry installers first.
    val candidates = context.javaClass.methods.asSequence()
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("opentelemetry") || name.contains("telemetry") || name.contains("otel")
        }
        .toList()

    for (method in candidates) {
        method.isAccessible = true
        val args = when (method.parameterTypes.size) {
            1 -> singleArgumentFor(method.parameterTypes[0], spanExporter, resource, configFunction)
            2 -> doubleArgumentsFor(method.parameterTypes, spanExporter, resource, configFunction)
            else -> null
        } ?: continue

        runCatching {
            method.invoke(context, *args)
        }.onSuccess {
            return
        }
    }

    val genericInstallers = context.javaClass.methods.asSequence()
        .filter { method ->
            val name = method.name.lowercase()
            name == "install" || name == "feature" || name == "use" || name == "add"
        }
        .toList()

    for (method in genericInstallers) {
        method.isAccessible = true
        val telemetryFeature = method.parameterTypes.firstOrNull { isTelemetryType(it) }
            ?.let(::instantiateTelemetryFeature)
            ?: continue

        val args = when (method.parameterTypes.size) {
            1 -> arrayOf<Any?>(telemetryFeature)
            2 -> when {
                method.parameterTypes[0].let(::isTelemetryType) && isFunctionType(method.parameterTypes[1]) ->
                    arrayOf<Any?>(telemetryFeature, configFunction)

                isFunctionType(method.parameterTypes[0]) && method.parameterTypes[1].let(::isTelemetryType) ->
                    arrayOf<Any?>(configFunction, telemetryFeature)

                method.parameterTypes[0].let(::isTelemetryType) && method.parameterTypes[1].isAssignableFrom(SpanExporter::class.java) ->
                    arrayOf<Any?>(telemetryFeature, spanExporter)

                method.parameterTypes[0].let(::isTelemetryType) && method.parameterTypes[1].isAssignableFrom(Resource::class.java) ->
                    arrayOf<Any?>(telemetryFeature, resource)

                else -> null
            }

            else -> null
        } ?: continue

        runCatching {
            method.invoke(context, *args)
        }.onSuccess {
            return
        }
    }

    // Fall back to direct property/method configuration if the feature exposes setters.
    context.applyNamedConfiguration("spanExporter", spanExporter)
    context.applyNamedConfiguration("exporter", spanExporter)
    context.applyNamedConfiguration("resource", resource)
    context.applyNamedConfiguration("serviceName", SERVICE_NAME)
    context.applyNamedConfiguration("serviceVersion", SERVICE_VERSION)
    context.applyNamedConfiguration("benchmarkTask", BENCHMARK_TASK)
}

private fun singleArgumentFor(
    parameterType: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
    configFunction: Any.() -> Unit,
): Array<Any?>? = when {
    isFunctionType(parameterType) -> arrayOf<Any?>(configFunction)
    isTelemetryType(parameterType) -> instantiateTelemetryFeature(parameterType)?.let { arrayOf<Any?>(it) }
    parameterType.isAssignableFrom(SpanExporter::class.java) -> arrayOf<Any?>(spanExporter)
    parameterType.isAssignableFrom(Resource::class.java) -> arrayOf<Any?>(resource)
    else -> null
}

private fun doubleArgumentsFor(
    parameterTypes: Array<Class<*>>,
    spanExporter: SpanExporter,
    resource: Resource,
    configFunction: Any.() -> Unit,
): Array<Any?>? {
    val args = parameterTypes.mapNotNull { type ->
        when {
            isFunctionType(type) -> configFunction
            isTelemetryType(type) -> instantiateTelemetryFeature(type)
            type.isAssignableFrom(SpanExporter::class.java) -> spanExporter
            type.isAssignableFrom(Resource::class.java) -> resource
            else -> null
        }
    }
    return if (args.size == parameterTypes.size) args.toTypedArray() else null
}

private fun configureOpenTelemetryReceiver(
    target: Any,
    spanExporter: SpanExporter,
    resource: Resource,
) {
    target.applyNamedConfiguration("spanExporter", spanExporter)
    target.applyNamedConfiguration("exporter", spanExporter)
    target.applyNamedConfiguration("resource", resource)
    target.applyNamedConfiguration("serviceName", SERVICE_NAME)
    target.applyNamedConfiguration("serviceVersion", SERVICE_VERSION)
    target.applyNamedConfiguration("benchmarkTask", BENCHMARK_TASK)
}

private fun isTelemetryType(type: Class<*>): Boolean {
    val name = type.name.lowercase()
    return name.contains("opentelemetry") || name.contains("telemetry") || name.contains("otel")
}

private fun instantiateTelemetryFeature(type: Class<*>): Any? {
    runCatching {
        val instanceField = type.getDeclaredField("INSTANCE")
        instanceField.isAccessible = true
        return instanceField.get(null)
    }

    runCatching {
        val constructor = type.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return null
        constructor.isAccessible = true
        return constructor.newInstance()
    }

    return null
}

private fun Any.applyNamedConfiguration(
    name: String,
    value: Any,
) {
    val exactMethods = javaClass.methods.filter { it.name.equals(name, ignoreCase = true) && it.parameterTypes.size == 1 }
    for (method in exactMethods) {
        if (!method.parameterTypes[0].isAssignableFrom(value.javaClass)) continue
        runCatching {
            method.isAccessible = true
            method.invoke(this, value)
        }.getOrNull()?.let { return }
    }

    val fields = javaClass.declaredFields.filter { it.name.equals(name, ignoreCase = true) }
    for (field in fields) {
        if (!field.type.isAssignableFrom(value.javaClass)) continue
        runCatching {
            field.isAccessible = true
            field.set(this, value)
        }.getOrNull()?.let { return }
    }
}
