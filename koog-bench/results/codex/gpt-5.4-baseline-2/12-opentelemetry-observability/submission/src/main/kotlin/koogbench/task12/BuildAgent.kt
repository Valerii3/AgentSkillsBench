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
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter
import kotlin.jvm.functions.Function1

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

private val serviceResource: Resource =
    Resource.create(
        Attributes.builder()
            .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
            .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
            .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
            .build(),
    )

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config =
        AIAgentConfig(
            prompt = prompt("task12-observability") { system("You are a helpful assistant.") },
            model = mockk<LLModel>(relaxed = true),
            maxAgentIterations = 20,
        )

    val features: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installOpenTelemetryFeature(spanExporter)
    }

    return createGraphAgent(executor, config, features)
}

@Suppress("UNCHECKED_CAST")
private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java

    val constructorCandidates =
        sequence {
            yieldAll(graphAgentClass.declaredConstructors.asSequence())
            yieldAll(graphAgentClass.constructors.asSequence())
        }.distinctBy { ctor ->
            ctor.parameterTypes.joinToString(separator = "#") { it.name }
        }

    val candidateArguments =
        listOf(
            arrayOf(executor, config, features),
            arrayOf(config, executor, features),
            arrayOf(executor, config),
            arrayOf(config, executor),
            arrayOf(executor, features),
            arrayOf(config, features),
            arrayOf(executor),
            arrayOf(config),
        )

    for (constructor in constructorCandidates) {
        for (args in candidateArguments) {
            if (constructor.parameterTypes.size == args.size && constructor.canAccept(args)) {
                val agent =
                    runCatching {
                        constructor.isAccessible = true
                        constructor.newInstance(*args)
                    }.getOrNull() ?: continue
                if (args.size >= 3) {
                    return agent as AIAgent<String, String>
                }
                if (invokeFeatureBlock(agent, features)) {
                    return agent as AIAgent<String, String>
                }
            }
        }
    }

    val companion = graphAgentClass.declaredClasses.firstOrNull { it.simpleName == "Companion" }
    if (companion != null) {
        val companionInstance =
            runCatching { companion.getDeclaredField("INSTANCE") }
                .getOrNull()
                ?.apply { isAccessible = true }
                ?.get(null)
                ?: runCatching { graphAgentClass.getDeclaredField("Companion") }
                    .getOrNull()
                    ?.apply { isAccessible = true }
                    ?.get(null)
                ?: error("Unable to access GraphAIAgent companion instance")
        val companionMethods = companion.declaredMethods.asSequence() + companion.methods.asSequence()
        for (method in companionMethods.distinctBy { it.name + "#" + it.parameterTypes.joinToString { p -> p.name } }) {
            val args =
                when (method.parameterTypes.size) {
                    3 -> arrayOf(executor, config, features)
                    2 -> arrayOf(executor, config)
                    1 -> arrayOf(executor)
                    else -> null
                } ?: continue
            if (method.returnType.isAssignableFrom(graphAgentClass) || AIAgent::class.java.isAssignableFrom(method.returnType)) {
                if (method.parameterTypes.size == args.size && method.parameterTypes.canAccept(args)) {
                    val agent =
                        runCatching {
                            method.isAccessible = true
                            method.invoke(companionInstance, *args)
                        }.getOrNull() ?: continue
                    if (args.size >= 3) {
                        return agent as AIAgent<String, String>
                    }
                    if (invokeFeatureBlock(agent, features)) {
                        return agent as AIAgent<String, String>
                    }
                }
            }
        }
    }

    error("Unable to construct GraphAIAgent with the available Koog runtime")
}

private fun Array<Class<*>>.canAccept(args: Array<Any?>): Boolean =
    indices.all { index -> parameterAccepts(this[index], args[index]) }

private fun java.lang.reflect.Constructor<*>.canAccept(args: Array<Any?>): Boolean =
    parameterTypes.canAccept(args)

private fun parameterAccepts(parameterType: Class<*>, value: Any?): Boolean {
    if (value == null) return !parameterType.isPrimitive
    if (parameterType.isAssignableFrom(value.javaClass)) return true

    return when (parameterType) {
        java.lang.Boolean.TYPE -> value is Boolean
        java.lang.Byte.TYPE -> value is Byte
        java.lang.Short.TYPE -> value is Short
        java.lang.Integer.TYPE -> value is Int
        java.lang.Long.TYPE -> value is Long
        java.lang.Float.TYPE -> value is Float
        java.lang.Double.TYPE -> value is Double
        java.lang.Character.TYPE -> value is Char
        else -> parameterType.isAssignableFrom(value.javaClass)
    }
}

private fun GraphAIAgent.FeatureContext.installOpenTelemetryFeature(spanExporter: SpanExporter) {
    val featureClassCandidates =
        listOf(
            "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
            "ai.koog.agents.features.opentelemetry.OpenTelemetry",
            "ai.koog.agents.features.opentelemetry.feature.OpenTelemetryFeature",
            "ai.koog.agents.features.telemetry.opentelemetry.feature.OpenTelemetry",
            "ai.koog.agents.features.observability.opentelemetry.feature.OpenTelemetry",
        )

    val featureInstance =
        featureClassCandidates.asSequence()
            .mapNotNull { fqcn ->
                runCatching { Class.forName(fqcn) }.getOrNull()
            }
            .mapNotNull { clazz ->
                val instanceField = runCatching { clazz.getDeclaredField("INSTANCE") }.getOrNull()
                when {
                    instanceField != null -> instanceField.apply { isAccessible = true }.get(null)
                    else -> runCatching { clazz.getDeclaredField("Companion") }
                        .getOrNull()
                        ?.apply { isAccessible = true }
                        ?.get(null)
                        ?: runCatching { clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }
                            .getOrNull()
                }
            }
            .firstOrNull()
            ?: return

    configureOpenTelemetryTarget(featureInstance, spanExporter)

    val contextClass = this.javaClass
    val targetMethods =
        contextClass.methods.asSequence() +
            contextClass.declaredMethods.asSequence()

    for (method in targetMethods.distinctBy { it.name + "#" + it.parameterTypes.joinToString { p -> p.name } }) {
        if (method.name !in setOf("install", "installFeature", "addFeature", "feature", "features", "configure", "setup", "withFeatures")) continue
        when (method.parameterTypes.size) {
            1 -> {
                if (method.parameterTypes[0].isAssignableFrom(featureInstance.javaClass)) {
                    method.isAccessible = true
                    method.invoke(this, featureInstance)
                    return
                }
            }
            2 -> {
                if (method.parameterTypes[0].isAssignableFrom(featureInstance.javaClass) &&
                    Function1::class.java.isAssignableFrom(method.parameterTypes[1])
                ) {
                    val configBlock = Function1<Any, Unit> { config ->
                        configureOpenTelemetryTarget(config, spanExporter)
                        Unit
                    }
                    method.isAccessible = true
                    method.invoke(this, featureInstance, configBlock)
                    return
                }
            }
        }
    }
}

private fun invokeFeatureBlock(target: Any, features: GraphAIAgent.FeatureContext.() -> Unit): Boolean {
    if (target is GraphAIAgent.FeatureContext) {
        return runCatching {
            features(target)
            true
        }.getOrDefault(false)
    }

    val targetClass = target.javaClass
    val methods =
        targetClass.methods.asSequence() +
            targetClass.declaredMethods.asSequence()

    for (method in methods.distinctBy { it.name + "#" + it.parameterTypes.joinToString { p -> p.name } }) {
        if (method.name !in setOf("install", "installFeature", "addFeature", "feature", "features", "configure", "setup", "withFeatures")) continue
        if (method.parameterTypes.size == 1 && Function1::class.java.isAssignableFrom(method.parameterTypes[0])) {
            val applied = runCatching {
                method.isAccessible = true
                method.invoke(target, features)
                true
            }.getOrDefault(false)
            if (applied) return true
        }
    }

    return false
}

private fun configureOpenTelemetryTarget(target: Any, spanExporter: SpanExporter) {
    setProperty(target, "spanExporter", spanExporter)
    setProperty(target, "exporter", spanExporter)
    setProperty(target, "resource", serviceResource)
    setProperty(target, "serviceName", SERVICE_NAME)
    setProperty(target, "serviceVersion", SERVICE_VERSION)
    setProperty(target, "benchmarkTask", BENCHMARK_TASK)
}

private fun setProperty(target: Any, propertyName: String, value: Any) {
    val type = target.javaClass
    val setterName = "set" + propertyName.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }

    val setter =
        type.methods.firstOrNull { method ->
            method.name == setterName &&
                method.parameterTypes.size == 1 &&
                parameterAccepts(method.parameterTypes[0], value)
        } ?: type.declaredMethods.firstOrNull { method ->
            method.name == setterName &&
                method.parameterTypes.size == 1 &&
                parameterAccepts(method.parameterTypes[0], value)
        }

    if (setter != null) {
        setter.isAccessible = true
        setter.invoke(target, value)
        return
    }

    val field =
        generateSequence(type) { it.superclass }
            .mapNotNull { klass -> runCatching { klass.getDeclaredField(propertyName) }.getOrNull() }
            .firstOrNull { parameterAccepts(it.type, value) }

    if (field != null) {
        field.isAccessible = true
        field.set(target, value)
    }
}
