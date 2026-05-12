package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter
import koogbench.benchAgentConfig
import java.lang.reflect.Executable
import java.lang.reflect.Method

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = benchAgentConfig("OpenTelemetry observability benchmark agent")

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installOpenTelemetryFeature(spanExporter)
        installExtraFeatures()
    }

    @Suppress("UNCHECKED_CAST")
    return createAgentInstance(config, executor, featureInstaller) as AIAgent<String, String>
}

private fun createAgentInstance(
    config: Any,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val candidateTypes = listOf(
        GraphAIAgent::class.java,
        AIAgent::class.java,
    )

    for (candidateType in candidateTypes) {
        candidateType.constructors
            .asSequence()
            .mapNotNull { constructor ->
                invokeExecutable(constructor, null, executor, config, featureInstaller)
            }
            .firstOrNull()
            ?.let { agent ->
                return installExtraFeaturesIfSupported(agent, featureInstaller)
            }

        findStaticFactoryMethods(candidateType).asSequence()
            .mapNotNull { method ->
                invokeExecutable(method, null, executor, config, featureInstaller)
            }
            .firstOrNull()
            ?.let { agent ->
                return installExtraFeaturesIfSupported(agent, featureInstaller)
            }

        val companion = candidateType.declaredClasses.firstOrNull { it.simpleName == "Companion" }?.let { companionClass ->
            companionClass.declaredFields.firstOrNull { it.name == "INSTANCE" }?.apply { isAccessible = true }?.get(null)
        }

        if (companion != null) {
            companion.javaClass.methods
                .filter { it.name in setOf("invoke", "create", "build", "from", "of") }
                .asSequence()
                .mapNotNull { method ->
                    invokeExecutable(method, companion, executor, config, featureInstaller)
                }
                .firstOrNull()
                ?.let { agent ->
                    return installExtraFeaturesIfSupported(agent, featureInstaller)
                }
        }
    }

    error("Unable to construct a Koog agent with the available runtime API")
}

private fun findStaticFactoryMethods(type: Class<*>): List<Method> =
    type.methods.filter { method ->
        java.lang.reflect.Modifier.isStatic(method.modifiers) &&
            method.name in setOf("invoke", "create", "build", "from", "of")
    }

private fun invokeExecutable(
    executable: Executable,
    instance: Any?,
    executor: PromptExecutor,
    config: Any,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val args = buildArguments(executable.parameterTypes, executor, config, featureInstaller) ?: return null
    return try {
        executable.isAccessible = true
        when (executable) {
            is java.lang.reflect.Constructor<*> -> executable.newInstance(*args)
            is Method -> executable.invoke(instance, *args)
            else -> null
        }
    } catch (_: Throwable) {
        null
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: Any,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()

    val featureFunction: Any = featureInstaller
    val args = ArrayList<Any?>(parameterTypes.size)

    for (parameterType in parameterTypes) {
        val argument = when {
            parameterType.isAssignableFrom(executor.javaClass) ||
                parameterType.isAssignableFrom(PromptExecutor::class.java) -> executor

            parameterType.isAssignableFrom(config.javaClass) ||
                parameterType.name.contains("AIAgentConfig") -> config

            parameterType.name.startsWith("kotlin.jvm.functions.") -> featureFunction

            parameterType == String::class.java -> "koog-bench-observability"

            else -> null
        }

        if (argument == null && parameterType.isPrimitive) {
            return null
        }
        if (argument == null && !parameterType.isPrimitive) {
            return null
        }
        args += argument
    }

    return args.toTypedArray()
}

private fun installExtraFeaturesIfSupported(
    agent: Any,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val methods = agent.javaClass.methods + agent.javaClass.declaredMethods
    for (method in methods.distinctBy { it.name + it.parameterTypes.joinToString(prefix = "(", postfix = ")") { p -> p.name } }) {
        val name = method.name.lowercase()
        if (!name.contains("feature") && !name.contains("install") && !name.contains("configure")) continue
        val args = if (method.parameterTypes.size == 1 && method.parameterTypes[0].name.startsWith("kotlin.jvm.functions.")) {
            arrayOf<Any?>(featureInstaller)
        } else {
            null
        }
        if (args != null) {
            try {
                method.isAccessible = true
                method.invoke(agent, *args)
                return agent
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }
    }
    return agent
}

private fun GraphAIAgent.FeatureContext.installOpenTelemetryFeature(spanExporter: SpanExporter) {
    val resource = Resource.create(
        Attributes.builder()
            .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
            .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
            .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
            .build(),
    )

    val context = this
    val candidateClasses = listOfNotNull(
        runCatching { Class.forName("ai.koog.agents.features.opentelemetry.feature.OpenTelemetry") }.getOrNull(),
        runCatching { Class.forName("ai.koog.agents.features.opentelemetry.OpenTelemetry") }.getOrNull(),
        runCatching { Class.forName("ai.koog.agents.features.otel.feature.OpenTelemetry") }.getOrNull(),
    )

    for (featureClass in candidateClasses) {
        val featureInstance = buildFeatureInstance(featureClass, spanExporter, resource)
        if (featureInstance != null && tryInstallFeature(context, featureInstance)) {
            return
        }

        if (tryInstallFeature(context, featureClass, spanExporter, resource)) {
            return
        }
    }

    tryConfigureTelemetryContext(context, spanExporter, resource)
}

private fun buildFeatureInstance(
    featureClass: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
): Any? {
    val constructors = featureClass.constructors

    for (constructor in constructors) {
        val args = when (constructor.parameterTypes.size) {
            0 -> emptyArray<Any?>()
            1 -> singleFeatureArgument(constructor.parameterTypes[0], spanExporter, resource)
            2 -> twoFeatureArguments(constructor.parameterTypes[0], constructor.parameterTypes[1], spanExporter, resource)
            else -> null
        } ?: continue

        return try {
            constructor.isAccessible = true
            constructor.newInstance(*args)
        } catch (_: Throwable) {
            null
        }
    }

    return null
}

private fun tryInstallFeature(
    context: Any,
    featureInstance: Any,
): Boolean {
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    for (method in methods.distinctBy { it.name + it.parameterTypes.joinToString(prefix = "(", postfix = ")") { p -> p.name } }) {
        val args = buildFeatureInstallArgs(method.parameterTypes, featureInstance) ?: continue
        try {
            method.isAccessible = true
            method.invoke(context, *args)
            return true
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }
    return false
}

private fun tryInstallFeature(
    context: Any,
    featureClass: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
): Boolean {
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    for (method in methods.distinctBy { it.name + it.parameterTypes.joinToString(prefix = "(", postfix = ")") { p -> p.name } }) {
        val args = buildFeatureClassInstallArgs(method.parameterTypes, featureClass, spanExporter, resource) ?: continue
        try {
            method.isAccessible = true
            method.invoke(context, *args)
            return true
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }
    return false
}

private fun buildFeatureInstallArgs(
    parameterTypes: Array<Class<*>>,
    featureInstance: Any,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()
    if (parameterTypes.size != 1) return null
    val parameterType = parameterTypes[0]
    return when {
        parameterType.isAssignableFrom(featureInstance.javaClass) -> arrayOf<Any?>(featureInstance)
        parameterType.name.startsWith("kotlin.jvm.functions.") -> arrayOf<Any?>(featureInstance)
        else -> null
    }
}

private fun buildFeatureClassInstallArgs(
    parameterTypes: Array<Class<*>>,
    featureClass: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()
    if (parameterTypes.size != 1) return null

    val parameterType = parameterTypes[0]
    return when {
        parameterType.isAssignableFrom(featureClass) -> arrayOf<Any?>(featureClass)
        parameterType.name.startsWith("kotlin.jvm.functions.") -> arrayOf<Any?>({ cfg: Any? ->
            configureTelemetryConfig(cfg, spanExporter, resource)
        })
        else -> null
    }
}

private fun singleFeatureArgument(
    parameterType: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
): Array<Any?>? = when {
    parameterType.isAssignableFrom(SpanExporter::class.java) -> arrayOf<Any?>(spanExporter)
    parameterType.isAssignableFrom(Resource::class.java) -> arrayOf<Any?>(resource)
    parameterType.name.startsWith("kotlin.jvm.functions.") -> arrayOf<Any?>({ cfg: Any? ->
        configureTelemetryConfig(cfg, spanExporter, resource)
    })
    else -> null
}

private fun twoFeatureArguments(
    first: Class<*>,
    second: Class<*>,
    spanExporter: SpanExporter,
    resource: Resource,
): Array<Any?>? {
    val firstArg = when {
        first.isAssignableFrom(SpanExporter::class.java) -> spanExporter
        first.isAssignableFrom(Resource::class.java) -> resource
        else -> null
    } ?: return null

    val secondArg = when {
        second.isAssignableFrom(SpanExporter::class.java) -> spanExporter
        second.isAssignableFrom(Resource::class.java) -> resource
        else -> null
    } ?: return null

    return arrayOf<Any?>(firstArg, secondArg)
}

private fun tryConfigureTelemetryContext(
    context: Any,
    spanExporter: SpanExporter,
    resource: Resource,
) {
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    for (method in methods.distinctBy { it.name + it.parameterTypes.joinToString(prefix = "(", postfix = ")") { p -> p.name } }) {
        val name = method.name.lowercase()
        if (!name.contains("telemetry") && !name.contains("otel")) continue

        val args = buildTelemetryArgs(method.parameterTypes, spanExporter, resource) ?: continue
        try {
            method.isAccessible = true
            method.invoke(context, *args)
            return
        } catch (_: Throwable) {
            // Keep searching.
        }
    }
}

private fun buildTelemetryArgs(
    parameterTypes: Array<Class<*>>,
    spanExporter: SpanExporter,
    resource: Resource,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()

    val args = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        val arg = when {
            parameterType.isAssignableFrom(SpanExporter::class.java) -> spanExporter
            parameterType.isAssignableFrom(Resource::class.java) -> resource
            parameterType.name.startsWith("kotlin.jvm.functions.") -> { cfg: Any? ->
                configureTelemetryConfig(cfg, spanExporter, resource)
            }
            parameterType.name.contains("OpenTelemetry", ignoreCase = true) -> {
                buildFeatureInstance(parameterType, spanExporter, resource)
            }
            else -> null
        }
        if (arg == null) return null
        args += arg
    }
    return args.toTypedArray()
}

private fun configureTelemetryConfig(
    config: Any?,
    spanExporter: SpanExporter,
    resource: Resource,
) {
    if (config == null) return

    val type = config.javaClass
    val methods = type.methods + type.declaredMethods
    for (method in methods) {
        if (method.parameterTypes.size != 1) continue
        val parameterType = method.parameterTypes[0]
        val value = when {
            parameterType.isAssignableFrom(SpanExporter::class.java) -> spanExporter
            parameterType.isAssignableFrom(Resource::class.java) -> resource
            else -> null
        } ?: continue

        val name = method.name.lowercase()
        if (name.contains("export") || name.contains("resource") || name.contains("span")) {
            try {
                method.isAccessible = true
                method.invoke(config, value)
            } catch (_: Throwable) {
                // Ignore and continue trying other setters.
            }
        }
    }

    val fields = type.declaredFields
    for (field in fields) {
        try {
            field.isAccessible = true
            when {
                field.type.isAssignableFrom(SpanExporter::class.java) -> field.set(config, spanExporter)
                field.type.isAssignableFrom(Resource::class.java) -> field.set(config, resource)
            }
        } catch (_: Throwable) {
            // Ignore.
        }
    }
}
