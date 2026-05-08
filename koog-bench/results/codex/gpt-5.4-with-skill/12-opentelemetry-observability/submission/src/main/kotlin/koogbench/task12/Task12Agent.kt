package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.OpenTelemetrySdk
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val SERVICE_NAME = "koog-bench-observability"
private const val SERVICE_VERSION = "1.0.0"
private const val BENCHMARK_TASK = "12-opentelemetry-observability"

private val OPEN_TELEMETRY_FEATURE_CLASS_NAMES = listOf(
    "ai.koog.agents.features.openTelemetry.feature.OpenTelemetry",
    "ai.koog.agents.features.openTelemetry.feature.OpenTelemetryFeature",
    "ai.koog.agents.features.openTelemetry.feature.OpenTelemetryKt",
    "ai.koog.agents.features.openTelemetry.OpenTelemetry",
    "ai.koog.agents.features.opentelemetry.feature.OpenTelemetry",
    "ai.koog.agents.features.opentelemetry.feature.OpenTelemetryFeature",
    "ai.koog.agents.features.opentelemetry.feature.OpenTelemetryKt",
    "ai.koog.agents.features.opentelemetry.OpenTelemetry",
    "ai.koog.agents.features.telemetry.feature.OpenTelemetry",
    "ai.koog.agents.features.observability.feature.OpenTelemetry",
)

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val telemetry = TelemetryObjects.create(spanExporter)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        installFeatures = {
            installKoogOpenTelemetry(this, telemetry)
            installExtraFeatures()
        },
    )
}

private data class TelemetryObjects(
    val spanExporter: SpanExporter,
    val resourceAttributes: Attributes,
    val resourceAttributeMap: Map<String, String>,
    val resource: Resource,
    val tracerProvider: SdkTracerProvider,
    val openTelemetrySdk: OpenTelemetrySdk,
) {
    companion object {
        fun create(spanExporter: SpanExporter): TelemetryObjects {
            val resourceAttributes = Attributes.builder()
                .put(AttributeKey.stringKey("service.name"), SERVICE_NAME)
                .put(AttributeKey.stringKey("service.version"), SERVICE_VERSION)
                .put(AttributeKey.stringKey("benchmark.task"), BENCHMARK_TASK)
                .build()

            val resourceAttributeMap = linkedMapOf(
                "service.name" to SERVICE_NAME,
                "service.version" to SERVICE_VERSION,
                "benchmark.task" to BENCHMARK_TASK,
            )

            val resource = Resource.create(resourceAttributes)
            val tracerProvider = SdkTracerProvider.builder()
                .setResource(resource)
                .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
                .build()
            val openTelemetrySdk = OpenTelemetrySdk.builder()
                .setTracerProvider(tracerProvider)
                .build()

            return TelemetryObjects(
                spanExporter = spanExporter,
                resourceAttributes = resourceAttributes,
                resourceAttributeMap = resourceAttributeMap,
                resource = resource,
                tracerProvider = tracerProvider,
                openTelemetrySdk = openTelemetrySdk,
            )
        }
    }
}

private fun installKoogOpenTelemetry(
    context: GraphAIAgent.FeatureContext,
    telemetry: TelemetryObjects,
) {
    val feature = OPEN_TELEMETRY_FEATURE_CLASS_NAMES
        .asSequence()
        .mapNotNull(::loadFeatureCandidate)
        .firstOrNull()
        ?: throw IllegalStateException("Koog OpenTelemetry feature class was not found on the classpath")

    val configBlock: (Any) -> Unit = { config ->
        configureTelemetryConfig(config, telemetry)
    }

    val installMethod = collectMethods(context.javaClass)
        .firstOrNull { method ->
            val parameters = method.parameterTypes
            method.name == "install" &&
                parameters.size == 2 &&
                isCompatibleType(parameters[0], feature) &&
                kotlin.jvm.functions.Function1::class.java.isAssignableFrom(parameters[1])
        }
        ?: throw IllegalStateException("Koog feature context does not expose install(feature, config)")

    installMethod.isAccessible = true
    installMethod.invoke(context, feature, configBlock)
}

private fun configureTelemetryConfig(config: Any, telemetry: TelemetryObjects) {
    assignCompatibleValue(
        target = config,
        names = listOf("openTelemetry", "openTelemetrySdk", "telemetry", "sdk", "otel"),
        value = telemetry.openTelemetrySdk,
    )
    assignCompatibleValue(
        target = config,
        names = listOf("tracerProvider", "sdkTracerProvider"),
        value = telemetry.tracerProvider,
    )
    assignCompatibleValue(
        target = config,
        names = listOf("spanExporter", "exporter"),
        value = telemetry.spanExporter,
    )
    assignCompatibleValue(
        target = config,
        names = listOf("resource"),
        value = telemetry.resource,
    )
    assignCompatibleValue(
        target = config,
        names = listOf("resourceAttributes", "attributes"),
        value = telemetry.resourceAttributes,
    )
    assignCompatibleValue(
        target = config,
        names = listOf("resourceAttributeMap", "attributeMap", "attributesMap"),
        value = telemetry.resourceAttributeMap,
    )
    assignCompatibleValue(config, listOf("serviceName"), SERVICE_NAME)
    assignCompatibleValue(config, listOf("serviceVersion"), SERVICE_VERSION)
    assignCompatibleValue(config, listOf("benchmarkTask"), BENCHMARK_TASK)

    addAttribute(config, "service.name", SERVICE_NAME)
    addAttribute(config, "service.version", SERVICE_VERSION)
    addAttribute(config, "benchmark.task", BENCHMARK_TASK)
    mergeAttributeMap(config, telemetry.resourceAttributeMap)
}

private fun addAttribute(target: Any, key: String, value: String) {
    invokeIfCompatible(target, listOf("attribute", "addAttribute", "putAttribute"), key, value)
    invokeIfCompatible(target, listOf("attribute", "addAttribute", "putAttribute"), AttributeKey.stringKey(key), value)
    invokeIfCompatible(target, listOf("resourceAttribute", "addResourceAttribute", "putResourceAttribute"), key, value)
    invokeIfCompatible(
        target,
        listOf("resourceAttribute", "addResourceAttribute", "putResourceAttribute"),
        AttributeKey.stringKey(key),
        value,
    )
}

private fun mergeAttributeMap(target: Any, values: Map<String, String>) {
    assignCompatibleValue(target, listOf("attributes", "resourceAttributes", "attributeMap"), values)

    collectFields(target.javaClass)
        .firstOrNull { field ->
            matchesName(field.name, listOf("attributes", "resourceAttributes", "attributeMap"), fuzzy = true)
        }
        ?.let { field ->
            field.isAccessible = true
            val currentValue = runCatching { field.get(target) }.getOrNull()
            if (currentValue is MutableMap<*, *>) {
                @Suppress("UNCHECKED_CAST")
                (currentValue as MutableMap<String, Any?>).putAll(values)
            }
        }
}

private fun assignCompatibleValue(target: Any, names: List<String>, value: Any): Boolean {
    return invokeMatchingSingleArgMethod(target, names, value, fuzzy = false) ||
        setMatchingField(target, names, value, fuzzy = false) ||
        invokeMatchingSingleArgMethod(target, names, value, fuzzy = true) ||
        setMatchingField(target, names, value, fuzzy = true)
}

private fun invokeMatchingSingleArgMethod(
    target: Any,
    names: List<String>,
    value: Any,
    fuzzy: Boolean,
): Boolean {
    val methods = collectMethods(target.javaClass)
        .filter { method ->
            val parameters = method.parameterTypes
            parameters.size == 1 &&
                isCompatibleType(parameters[0], value) &&
                method.name != "install" &&
                matchesMethodName(method.name, names, fuzzy)
        }

    val method = methods.firstOrNull() ?: return false
    method.isAccessible = true
    method.invoke(target, value)
    return true
}

private fun setMatchingField(
    target: Any,
    names: List<String>,
    value: Any,
    fuzzy: Boolean,
): Boolean {
    val field = collectFields(target.javaClass)
        .firstOrNull { field ->
            isCompatibleType(field.type, value) && matchesName(field.name, names, fuzzy)
        }
        ?: return false

    field.isAccessible = true
    field.set(target, value)
    return true
}

private fun invokeIfCompatible(target: Any, names: List<String>, vararg args: Any): Boolean {
    val methods = collectMethods(target.javaClass)
        .filter { method ->
            val parameters = method.parameterTypes
            parameters.size == args.size && matchesMethodName(method.name, names, fuzzy = true) &&
                parameters.indices.all { index -> isCompatibleType(parameters[index], args[index]) }
        }

    val method = methods.firstOrNull() ?: return false
    method.isAccessible = true
    method.invoke(target, *args)
    return true
}

private fun loadFeatureCandidate(className: String): Any? {
    return runCatching {
        val clazz = Class.forName(className)

        staticFieldValue(clazz, "INSTANCE")
            ?: staticFieldValue(clazz, "OpenTelemetry")
            ?: collectMethods(clazz)
                .firstOrNull { method ->
                    method.parameterCount == 0 &&
                        Modifier.isStatic(method.modifiers) &&
                        method.name.contains("OpenTelemetry", ignoreCase = true)
                }
                ?.let { method ->
                    method.isAccessible = true
                    method.invoke(null)
                }
            ?: clazz.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }.getOrNull()
}

private fun staticFieldValue(clazz: Class<*>, fieldName: String): Any? {
    val field = declaredField(clazz, fieldName) ?: return null
    field.isAccessible = true
    return runCatching { field.get(null) }.getOrNull()
}

private fun declaredField(clazz: Class<*>, name: String): Field? {
    return collectFields(clazz).firstOrNull { it.name == name }
}

private fun collectMethods(clazz: Class<*>): List<Method> {
    val methodsByKey = linkedMapOf<String, Method>()

    clazz.methods.forEach { method ->
        if (!method.name.contains("\$default")) {
            methodsByKey.putIfAbsent(methodKey(method), method)
        }
    }
    clazz.declaredMethods.forEach { method ->
        if (!method.name.contains("\$default")) {
            methodsByKey.putIfAbsent(methodKey(method), method)
        }
    }

    return methodsByKey.values.toList()
}

private fun collectFields(clazz: Class<*>): List<Field> {
    val fieldsByKey = linkedMapOf<String, Field>()

    clazz.fields.forEach { field ->
        fieldsByKey.putIfAbsent(field.name, field)
    }
    clazz.declaredFields.forEach { field ->
        fieldsByKey.putIfAbsent(field.name, field)
    }

    return fieldsByKey.values.toList()
}

private fun methodKey(method: Method): String {
    val parameterNames = method.parameterTypes.joinToString(",") { it.name }
    return "${method.name}($parameterNames)"
}

private fun matchesMethodName(name: String, candidates: List<String>, fuzzy: Boolean): Boolean {
    return matchesName(name, candidates, fuzzy) ||
        matchesName(name.removePrefix("set"), candidates, fuzzy)
}

private fun matchesName(name: String, candidates: List<String>, fuzzy: Boolean): Boolean {
    val normalizedName = name.lowercase()
    return candidates.any { candidate ->
        val normalizedCandidate = candidate.lowercase()
        if (fuzzy) {
            normalizedName.contains(normalizedCandidate)
        } else {
            normalizedName == normalizedCandidate
        }
    }
}

private fun isCompatibleType(type: Class<*>, value: Any): Boolean {
    return wrap(type).isAssignableFrom(value.javaClass)
}

private fun wrap(type: Class<*>): Class<*> {
    return when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        else -> type
    }
}
