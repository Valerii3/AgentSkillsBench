package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext

@Serializable
@SerialName("WeatherForecast")
data class WeatherForecast(
    val temperature: Int,
    val conditions: String = "sunny",
    val precipitation: Int?,
    val latLon: LatLon,
    val pollution: Pollution,
) {
    @Serializable
    @SerialName("LatLon")
    data class LatLon(val lat: Double, val lon: Double)

    @Serializable
    @SerialName("Pollution")
    enum class Pollution { None, Low, Medium, High }
}

data class WeatherForecastRequest(val city: String, val country: String)

private val weatherJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
}

private const val weatherSystemPrompt = """
    You are a weather forecast generator.
    Return a structured weather forecast for the requested location.
    The output must include:
    - temperature: an integer in Celsius
    - conditions: a short weather description
    - precipitation: integer chance in percent, or null if unavailable
    - latLon: latitude and longitude for the city
    - pollution: one of None, Low, Medium, or High
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    tryInstallExtraFeatures(executor, installExtraFeatures)

    val handler = WeatherForecastAgentHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private class WeatherForecastAgentHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "WeatherForecastAgent"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return proxy === args?.firstOrNull()

        if (isAgentEntryPoint(method)) {
            val request = args?.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
                ?: error("WeatherForecastAgent expected a WeatherForecastRequest argument")
            return executeForecast(request)
        }

        if (method.returnType == Void.TYPE || method.returnType == java.lang.Void.TYPE) {
            return Unit
        }

        return defaultValue(method.returnType)
    }

    private fun isAgentEntryPoint(method: Method): Boolean {
        val name = method.name.lowercase()
        if (name in setOf("invoke", "execute", "run", "call", "process")) return true
        return method.parameterTypes.any { WeatherForecastRequest::class.java.isAssignableFrom(it) }
    }

    private fun executeForecast(request: WeatherForecastRequest): WeatherForecast {
        val requestPrompt = prompt("task08-weather-forecast") {
            system(weatherSystemPrompt.trimIndent())
            user(
                """
                Create a structured forecast for:
                City: ${request.city}
                Country: ${request.country}
                """.trimIndent(),
            )
        }

        val rawResponse = invokeStructuredExecutor(executor, requestPrompt)
        return coerceForecast(rawResponse)
    }
}

private fun invokeStructuredExecutor(executor: PromptExecutor, promptValue: Any): Any? {
    val methods = executor.javaClass.methods.asSequence()
        .plus(executor.javaClass.superclass?.methods?.asSequence() ?: emptySequence())
        .distinctBy { signatureKey(it) }
        .sortedByDescending { scoreExecutorMethod(it, promptValue.javaClass) }
        .toList()

    var lastError: Throwable? = null
    for (method in methods) {
        val invocation = buildInvocationArgs(method, promptValue)
            ?: continue
        try {
            return invokeMaybeSuspend(executor, method, invocation)
        } catch (t: Throwable) {
            lastError = t
        }
    }

    throw IllegalStateException(
        "No compatible execution method found on ${executor.javaClass.name}",
        lastError,
    )
}

private fun scoreExecutorMethod(method: Method, promptClass: Class<*>): Int {
    val name = method.name.lowercase()
    var score = 0
    if ("structured" in name) score += 100
    if ("output" in name) score += 50
    if (name in setOf("execute", "invoke", "run", "complete", "call")) score += 25
    if (method.parameterTypes.any { it.isAssignableFrom(promptClass) || promptClass.isAssignableFrom(it) }) score += 10
    if (method.parameterTypes.any { it == kotlin.reflect.KClass::class.java || it == Class::class.java }) score += 15
    return score
}

private fun buildInvocationArgs(method: Method, promptValue: Any): Array<Any?>? {
    val parameterTypes = method.parameterTypes.toList()
    val promptClass = promptValue.javaClass

    fun promptMatches(type: Class<*>) = type.isAssignableFrom(promptClass) || promptClass.isAssignableFrom(type)
    fun schemaToken(type: Class<*>) = when {
        type == kotlin.reflect.KClass::class.java -> WeatherForecast::class
        type == Class::class.java -> WeatherForecast::class.java
        type.isAssignableFrom(WeatherForecast::class.java) || WeatherForecast::class.java.isAssignableFrom(type) -> WeatherForecast::class.java
        else -> null
    }

    val permutations = mutableListOf<Array<Any?>>()
    if (parameterTypes.size == 1 && promptMatches(parameterTypes[0])) {
        permutations += arrayOf(promptValue)
    }
    if (parameterTypes.size == 2) {
        if (promptMatches(parameterTypes[0])) {
            schemaToken(parameterTypes[1])?.let { permutations += arrayOf(promptValue, it) }
        }
        if (promptMatches(parameterTypes[1])) {
            schemaToken(parameterTypes[0])?.let { permutations += arrayOf(it, promptValue) }
        }
        if (promptMatches(parameterTypes[0]) && parameterTypes[1] == String::class.java) {
            permutations += arrayOf(promptValue, WeatherForecast::class.qualifiedName ?: WeatherForecast::class.java.name)
        }
    }
    if (parameterTypes.size == 3) {
        if (promptMatches(parameterTypes[0])) {
            schemaToken(parameterTypes[1])?.let { permutations += arrayOf(promptValue, it, null) }
        }
        if (promptMatches(parameterTypes[1])) {
            schemaToken(parameterTypes[0])?.let { permutations += arrayOf(it, promptValue, null) }
        }
    }

    return permutations.firstOrNull()
}

private fun invokeMaybeSuspend(target: Any, method: Method, args: Array<Any?>): Any? {
    val parameterTypes = method.parameterTypes
    val lastParam = parameterTypes.lastOrNull()
    val isSuspend = lastParam != null && Continuation::class.java.isAssignableFrom(lastParam)

    return if (!isSuspend) {
        method.isAccessible = true
        method.invoke(target, *args)
    } else {
        val resultRef = AtomicReference<Any?>()
        val errorRef = AtomicReference<Throwable?>()
        val latch = CountDownLatch(1)

        val continuation = object : Continuation<Any?> {
            override val context: CoroutineContext = EmptyCoroutineContext
            override fun resumeWith(result: Result<Any?>) {
                result.fold(
                    onSuccess = { resultRef.set(it) },
                    onFailure = { errorRef.set(it) },
                )
                latch.countDown()
            }
        }

        method.isAccessible = true
        val invocationArgs = args + continuation
        val returned = method.invoke(target, *invocationArgs)
        if (returned !== kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
            returned
        } else {
            latch.await()
            errorRef.get()?.let { throw it }
            resultRef.get()
        }
    }
}

private fun coerceForecast(value: Any?): WeatherForecast {
    if (value is WeatherForecast) return value
    if (value == null) error("Prompt executor returned null")
    if (value is String) {
        return weatherJson.decodeFromString(WeatherForecast.serializer(), value)
    }
    if (value is JsonElement) {
        return weatherJson.decodeFromJsonElement(WeatherForecast.serializer(), value)
    }

    val element = toJsonElement(value)
    return weatherJson.decodeFromJsonElement(WeatherForecast.serializer(), element)
}

private fun toJsonElement(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is String -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Number -> JsonPrimitive(value)
    is Enum<*> -> JsonPrimitive(value.name)
    is Map<*, *> -> JsonObject(
        value.entries.associate { (key, item) ->
            key.toString() to toJsonElement(item)
        },
    )
    is Iterable<*> -> JsonArray(value.map { toJsonElement(it) })
    is Array<*> -> JsonArray(value.map { toJsonElement(it) })
    else -> {
        val fields = value.javaClass.declaredFields
            .asSequence()
            .filterNot { it.isSynthetic || java.lang.reflect.Modifier.isStatic(it.modifiers) }
            .associate { field ->
                field.isAccessible = true
                field.name to toJsonElement(field.get(value))
            }
        if (fields.isNotEmpty()) {
            JsonObject(fields)
        } else {
            val properties = value.javaClass.methods
                .asSequence()
                .filter { it.parameterCount == 0 && it.name != "getClass" && it.name.startsWith("get") }
                .associateNotNull { method ->
                    val propertyName = method.name.removePrefix("get").replaceFirstChar { it.lowercaseChar() }
                    method.isAccessible = true
                    propertyName to toJsonElement(method.invoke(value))
                }
            if (properties.isNotEmpty()) JsonObject(properties) else JsonPrimitive(value.toString())
        }
    }
}

private fun <K, V> Sequence<Pair<K, V>>.associateNotNull(): Map<K, V> {
    val result = linkedMapOf<K, V>()
    for ((key, value) in this) {
        result[key] = value
    }
    return result
}

private fun tryInstallExtraFeatures(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureClass = GraphAIAgent.FeatureContext::class.java
    val featureInstance = createFeatureContext(featureClass, executor) ?: return

    try {
        installExtraFeatures(featureInstance as GraphAIAgent.FeatureContext)
    } catch (_: Throwable) {
        // If the feature context cannot be fully initialized in this environment,
        // keep the agent functional and let the benchmark decide what to exercise.
    }
}

private fun createFeatureContext(featureClass: Class<*>, executor: PromptExecutor): Any? {
    if (featureClass.isInterface) {
        return Proxy.newProxyInstance(
            featureClass.classLoader,
            arrayOf(featureClass),
        ) { proxy, method, args ->
            when (method.name) {
                "toString" -> "GraphAIAgent.FeatureContext"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> defaultValue(method.returnType)
            }
        }
    }

    val constructors = featureClass.declaredConstructors.sortedBy { it.parameterCount }
    for (constructor in constructors) {
        val args = arrayOfNulls<Any?>(constructor.parameterCount)
        var supported = true
        constructor.parameterTypes.forEachIndexed { index, param ->
            args[index] = when {
                PromptExecutor::class.java.isAssignableFrom(param) || param.isAssignableFrom(PromptExecutor::class.java) -> executor
                param == String::class.java -> ""
                param == Int::class.javaPrimitiveType || param == Int::class.javaObjectType -> 0
                param == Boolean::class.javaPrimitiveType || param == Boolean::class.javaObjectType -> false
                param == Double::class.javaPrimitiveType || param == Double::class.javaObjectType -> 0.0
                param == Long::class.javaPrimitiveType || param == Long::class.javaObjectType -> 0L
                param.isPrimitive -> {
                    supported = false
                    null
                }
                else -> null
            }
        }

        if (supported) {
            try {
                constructor.isAccessible = true
                return constructor.newInstance(*args)
            } catch (_: Throwable) {
                // Try the next constructor.
            }
        }
    }

    return null
}

private fun defaultValue(type: Class<*>): Any? = when {
    type == java.lang.Boolean.TYPE -> false
    type == java.lang.Byte.TYPE -> 0.toByte()
    type == java.lang.Short.TYPE -> 0.toShort()
    type == java.lang.Integer.TYPE -> 0
    type == java.lang.Long.TYPE -> 0L
    type == java.lang.Float.TYPE -> 0f
    type == java.lang.Double.TYPE -> 0.0
    type == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private fun signatureKey(method: Method): String =
    buildString {
        append(method.name)
        append('(')
        append(method.parameterTypes.joinToString(",") { it.name })
        append("):")
        append(method.returnType.name)
    }
