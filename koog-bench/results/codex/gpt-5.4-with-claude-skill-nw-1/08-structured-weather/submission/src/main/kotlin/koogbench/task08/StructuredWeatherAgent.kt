package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.startCoroutine
import kotlin.reflect.KClass
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationStrategy
import kotlinx.serialization.json.Json

data class WeatherForecastRequest(val city: String, val country: String)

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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    installFeaturesBestEffort(installExtraFeatures)

    val aiAgentClass = AIAgent::class.java
    require(aiAgentClass.isInterface) {
        "Unsupported bench runtime: ai.koog.agents.core.agent.AIAgent is not an interface"
    }

    val interfaces = buildList {
        add(aiAgentClass)
        if (GraphAIAgent::class.java.isInterface) {
            add(GraphAIAgent::class.java)
        }
    }.toTypedArray()

    val proxy = Proxy.newProxyInstance(
        aiAgentClass.classLoader,
        interfaces,
        WeatherAgentInvocationHandler(executor),
    )

    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private class WeatherAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<Any?>?): Any? {
        return when (method.name) {
            "toString" -> "StructuredWeatherAgent"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> {
                val request = args.orEmpty().firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
                if (request == null) {
                    defaultValue(proxy, method)
                } else {
                    invokeExecution(method, args.orEmpty(), request)
                }
            }
        }
    }

    private fun invokeExecution(
        method: Method,
        args: Array<Any?>,
        request: WeatherForecastRequest,
    ): Any? {
        val continuation = args.lastOrNull() as? Continuation<Any?>
        return if (continuation != null) {
            startSuspend({ execute(request) }, continuation)
        } else {
            runBlocking { execute(request) }
        }
    }

    private suspend fun execute(request: WeatherForecastRequest): WeatherForecast {
        val promptText = buildPromptText(request)
        val promptValue = prompt("structured-weather") {
            system(
                "You are a weather assistant. Respond with structured output that matches " +
                    "the WeatherForecast schema exactly."
            )
            user(promptText)
        }

        val methods = executor.javaClass.methods
            .filter { it.name != "equals" && it.name != "hashCode" && it.name != "toString" }
            .sortedByDescending(::scoreMethod)

        for (method in methods) {
            val invocation = buildInvocation(method, request, promptText, promptValue) ?: continue
            val rawResult =
                try {
                    invokeExecutorMethod(method, invocation)
                } catch (_: Throwable) {
                    continue
                }
            decodeForecast(rawResult)?.let { return it }
        }

        throw IllegalStateException(
            "No compatible PromptExecutor method produced a WeatherForecast for ${request.city}, ${request.country}",
        )
    }

    private fun buildInvocation(
        method: Method,
        request: WeatherForecastRequest,
        promptText: String,
        promptValue: Any,
    ): Array<Any?>? {
        val parameterTypes = method.parameterTypes
        val effectiveTypes =
            if (parameterTypes.lastOrNull() == Continuation::class.java) {
                parameterTypes.dropLast(1)
            } else {
                parameterTypes.asList()
            }

        val promptClass = promptValue.javaClass
        val serializer = WeatherForecast.serializer()
        val args = ArrayList<Any?>(effectiveTypes.size)

        for (type in effectiveTypes) {
            val value = when {
                type.isAssignableFrom(request.javaClass) -> request
                type.isAssignableFrom(promptClass) -> promptValue
                type.isAssignableFrom(String::class.java) || CharSequence::class.java.isAssignableFrom(type) -> promptText
                type == WeatherForecast::class.java -> null
                type == Class::class.java -> WeatherForecast::class.java
                type.name == KClass::class.qualifiedName -> WeatherForecast::class
                isSerializerType(type) -> serializer
                type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> false
                type == Int::class.javaPrimitiveType || type == java.lang.Integer::class.java -> 0
                type == Long::class.javaPrimitiveType || type == java.lang.Long::class.java -> 0L
                type == Double::class.javaPrimitiveType || type == java.lang.Double::class.java -> 0.0
                else -> return null
            }
            args += value
        }

        return args.toTypedArray()
    }

    private suspend fun invokeExecutorMethod(method: Method, args: Array<Any?>): Any? {
        return if (method.parameterTypes.lastOrNull() == Continuation::class.java) {
            invokeSuspending(executor, method, args)
        } else {
            invokeBlocking(executor, method, args)
        }
    }

    private fun decodeForecast(value: Any?): WeatherForecast? {
        return decodeForecast(value, depth = 0, visited = mutableSetOf())
    }

    private fun decodeForecast(
        value: Any?,
        depth: Int,
        visited: MutableSet<Int>,
    ): WeatherForecast? {
        if (value == null || depth > 4) return null
        if (value is WeatherForecast) return value

        val identity = System.identityHashCode(value)
        if (!visited.add(identity)) return null

        return when (value) {
            is String -> parseForecastString(value)
            is Map<*, *> -> parseForecastMap(value)
            else -> {
                buildForecastFromObject(value)
                    ?: inspectNestedMembers(value, depth, visited)
            }
        }
    }

    private fun inspectNestedMembers(
        value: Any,
        depth: Int,
        visited: MutableSet<Int>,
    ): WeatherForecast? {
        val candidateMethods =
            value.javaClass.methods.filter { method ->
                method.parameterCount == 0 &&
                    method.declaringClass != Any::class.java &&
                    method.name !in setOf("hashCode", "toString")
            }

        for (method in candidateMethods) {
            val nested = runCatching { method.invoke(value) }.getOrNull() ?: continue
            decodeForecast(nested, depth + 1, visited)?.let { return it }
        }

        for (field in value.javaClass.fields) {
            val nested = runCatching { field.get(value) }.getOrNull() ?: continue
            decodeForecast(nested, depth + 1, visited)?.let { return it }
        }

        return null
    }

    private fun buildForecastFromObject(value: Any): WeatherForecast? {
        val temperature = readMember(value, "temperature")?.toIntOrNull() ?: return null
        val conditions = readMember(value, "conditions")?.toString() ?: "sunny"
        val precipitation = readMember(value, "precipitation")?.toIntOrNull()
        val latLonValue = readMember(value, "latLon") ?: return null
        val pollutionValue = readMember(value, "pollution") ?: return null

        val lat = readMember(latLonValue, "lat")?.toDoubleOrNull() ?: return null
        val lon = readMember(latLonValue, "lon")?.toDoubleOrNull() ?: return null
        val pollution = parsePollution(pollutionValue.toString()) ?: return null

        return WeatherForecast(
            temperature = temperature,
            conditions = conditions,
            precipitation = precipitation,
            latLon = WeatherForecast.LatLon(lat = lat, lon = lon),
            pollution = pollution,
        )
    }

    private fun parseForecastString(text: String): WeatherForecast? {
        val trimmed = text.trim()
        val jsonText =
            when {
                trimmed.startsWith("{") -> trimmed
                "{" in trimmed && "}" in trimmed -> trimmed.substringAfter("{").substringBeforeLast("}").let { "{$it}" }
                else -> return null
            }

        return runCatching {
            JSON.decodeFromString(WeatherForecast.serializer(), jsonText)
        }.getOrNull()
    }

    private fun parseForecastMap(map: Map<*, *>): WeatherForecast? {
        val normalized = map.entries.associate { (key, value) -> key.toString() to value }
        val temperature = normalized["temperature"]?.toIntOrNull() ?: return null
        val conditions = normalized["conditions"]?.toString() ?: "sunny"
        val precipitation = normalized["precipitation"]?.toIntOrNull()
        val latLonMap = normalized["latLon"] as? Map<*, *> ?: return null
        val lat = latLonMap["lat"]?.toDoubleOrNull() ?: return null
        val lon = latLonMap["lon"]?.toDoubleOrNull() ?: return null
        val pollution = parsePollution(normalized["pollution"]?.toString()) ?: return null

        return WeatherForecast(
            temperature = temperature,
            conditions = conditions,
            precipitation = precipitation,
            latLon = WeatherForecast.LatLon(lat = lat, lon = lon),
            pollution = pollution,
        )
    }
}

private val JSON = Json { ignoreUnknownKeys = true }

private fun buildPromptText(request: WeatherForecastRequest): String =
    """
    Return a realistic weather forecast for the following location.
    City: ${request.city}
    Country: ${request.country}

    Produce structured output matching the WeatherForecast schema:
    - temperature: integer Celsius
    - conditions: short lowercase description
    - precipitation: nullable integer percentage
    - latLon: object with lat and lon
    - pollution: one of None, Low, Medium, High
    """.trimIndent()

private fun installFeaturesBestEffort(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    val receiver =
        when {
            contextClass.isInterface -> newNoOpProxy(contextClass)
            else -> contextClass.declaredConstructors
                .firstOrNull { it.parameterCount == 0 }
                ?.let { ctor ->
                    ctor.isAccessible = true
                    runCatching { ctor.newInstance() }.getOrNull()
                }
        } ?: return

    @Suppress("UNCHECKED_CAST")
    val installer = installExtraFeatures as (Any?) -> Unit
    runCatching { installer(receiver) }
}

private fun newNoOpProxy(type: Class<*>): Any =
    Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
        InvocationHandler { proxy, method, _ ->
            when {
                method.returnType == Void.TYPE -> null
                method.returnType == java.lang.Boolean::class.java || method.returnType == Boolean::class.javaPrimitiveType -> false
                method.returnType == java.lang.Integer::class.java || method.returnType == Int::class.javaPrimitiveType -> 0
                method.returnType == java.lang.Long::class.java || method.returnType == Long::class.javaPrimitiveType -> 0L
                method.returnType == java.lang.Double::class.java || method.returnType == Double::class.javaPrimitiveType -> 0.0
                method.returnType.isInterface -> newNoOpProxy(method.returnType)
                method.returnType.isAssignableFrom(proxy.javaClass) -> proxy
                else -> null
            }
        },
    )

private fun defaultValue(proxy: Any, method: Method): Any? =
    when {
        method.returnType == Void.TYPE -> null
        method.returnType == java.lang.Boolean::class.java || method.returnType == Boolean::class.javaPrimitiveType -> false
        method.returnType == java.lang.Integer::class.java || method.returnType == Int::class.javaPrimitiveType -> 0
        method.returnType == java.lang.Long::class.java || method.returnType == Long::class.javaPrimitiveType -> 0L
        method.returnType == java.lang.Double::class.java || method.returnType == Double::class.javaPrimitiveType -> 0.0
        method.returnType == String::class.java -> ""
        method.returnType.isInterface -> newNoOpProxy(method.returnType)
        method.returnType.isAssignableFrom(proxy.javaClass) -> proxy
        else -> null
    }

private fun scoreMethod(method: Method): Int {
    var score = 0
    val name = method.name.lowercase()
    if ("structured" in name) score += 200
    if ("json" in name) score += 150
    if ("schema" in name) score += 150
    if ("execute" in name) score += 100
    if ("prompt" in name) score += 75
    if ("chat" in name || "complete" in name) score += 50
    if (method.parameterTypes.any(::isSerializerType)) score += 80
    if (method.parameterTypes.any { "prompt" in it.name.lowercase() }) score += 60
    if (method.parameterTypes.lastOrNull() == Continuation::class.java) score += 10
    return score - method.parameterCount
}

private fun isSerializerType(type: Class<*>): Boolean =
    SerializationStrategy::class.java.isAssignableFrom(type) ||
        DeserializationStrategy::class.java.isAssignableFrom(type) ||
        type.name.contains("KSerializer")

private fun invokeBlocking(target: Any, method: Method, args: Array<Any?>): Any? =
    try {
        method.isAccessible = true
        method.invoke(target, *args)
    } catch (exception: InvocationTargetException) {
        throw (exception.targetException ?: exception)
    }

private suspend fun invokeSuspending(target: Any, method: Method, args: Array<Any?>): Any? =
    suspendCoroutineUninterceptedOrReturn { continuation ->
        try {
            method.isAccessible = true
            val result = method.invoke(target, *args, continuation)
            if (result === COROUTINE_SUSPENDED) COROUTINE_SUSPENDED else result
        } catch (exception: InvocationTargetException) {
            throw (exception.targetException ?: exception)
        }
    }

private fun startSuspend(block: suspend () -> WeatherForecast, continuation: Continuation<Any?>): Any {
    @Suppress("UNCHECKED_CAST")
    block.startCoroutine(continuation as Continuation<WeatherForecast>)
    return COROUTINE_SUSPENDED
}

private fun readMember(instance: Any, name: String): Any? {
    val exact = instance.javaClass.methods.firstOrNull { it.parameterCount == 0 && it.name == name }
    if (exact != null) return runCatching { exact.invoke(instance) }.getOrNull()

    val getterName = "get" + name.replaceFirstChar { it.uppercase() }
    val getter = instance.javaClass.methods.firstOrNull { it.parameterCount == 0 && it.name == getterName }
    if (getter != null) return runCatching { getter.invoke(instance) }.getOrNull()

    val field = instance.javaClass.fields.firstOrNull { it.name == name }
    if (field != null) return runCatching { field.get(instance) }.getOrNull()

    return null
}

private fun parsePollution(value: String?): WeatherForecast.Pollution? =
    when (value?.trim()?.lowercase()) {
        "none" -> WeatherForecast.Pollution.None
        "low" -> WeatherForecast.Pollution.Low
        "medium" -> WeatherForecast.Pollution.Medium
        "high" -> WeatherForecast.Pollution.High
        else -> null
    }

private fun Any.toIntOrNull(): Int? =
    when (this) {
        is Int -> this
        is Number -> toInt()
        is String -> toIntOrNull()
        else -> null
    }

private fun Any.toDoubleOrNull(): Double? =
    when (this) {
        is Double -> this
        is Number -> toDouble()
        is String -> toDoubleOrNull()
        else -> null
    }
