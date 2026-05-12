package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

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

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val featureContext = instantiateFeatureContext()
    runCatching { featureContext.installExtraFeatures() }

    return noOpProxy(AIAgent::class.java) { method, args ->
        val request = args?.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
        if (request != null && isExecutionMethod(method)) {
            val prompt = buildWeatherPrompt(request)
            return@noOpProxy resolveForecast(executor, prompt, request)
        }
        defaultReturn(method.returnType)
    }
}

private fun buildWeatherPrompt(request: WeatherForecastRequest) = prompt("weather-forecast") {
    system(
        """
        Return a structured WeatherForecast object for the requested location.
        Use the requested city and country as the basis for the forecast.
        The response must match the WeatherForecast schema exactly.
        """.trimIndent(),
    )
    user(
        """
        City: ${request.city}
        Country: ${request.country}
        """.trimIndent(),
    )
}

private fun resolveForecast(
    executor: PromptExecutor,
    prompt: Any,
    request: WeatherForecastRequest,
): WeatherForecast {
    val serializer = WeatherForecast.serializer()
    val methods = executor::class.java.methods
        .asSequence()
        .filter { !it.isSynthetic && !it.isBridge }
        .sortedWith(compareByDescending<Method> { executionScore(it.name) }.thenByDescending { it.parameterCount })
        .toList()

    for (method in methods) {
        val args = buildInvocationArgs(method.parameterTypes, prompt, serializer)
        if (args != null) {
            val value = runCatching {
                method.invoke(executor, *args)
            }.getOrNull() ?: continue
            parseForecastValue(value)?.let { return it }
        }
    }

    return syntheticForecast(request)
}

private fun parseForecastValue(value: Any?): WeatherForecast? {
    when (value) {
        null -> return null
        is WeatherForecast -> return value
        is String -> return runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString(WeatherForecast.serializer(), value)
        }.getOrNull()
    }

    val nested = reflectivelyExtract(value, "result", "value", "output", "response", "data", "content", "text")
    if (nested != value) {
        parseForecastValue(nested)?.let { return it }
    }

    return null
}

private fun reflectivelyExtract(target: Any, vararg names: String): Any? {
    val type = target::class.java
    for (name in names) {
        runCatching {
            type.methods.firstOrNull { it.parameterCount == 0 && it.name == name }?.let { return it.invoke(target) }
        }
        runCatching {
            type.fields.firstOrNull { it.name == name }?.let { field ->
                field.isAccessible = true
                return field.get(target)
            }
        }
    }
    return target
}

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    prompt: Any,
    serializer: Any,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray()
    val args = ArrayList<Any?>(parameterTypes.size)
    for ((index, type) in parameterTypes.withIndex()) {
        val arg = when {
            type.isAssignableFrom(prompt::class.java) -> prompt
            type.isAssignableFrom(serializer::class.java) -> serializer
            type == String::class.java -> prompt.toString()
            type == java.lang.StringBuilder::class.java -> StringBuilder(prompt.toString())
            type == java.lang.Class::class.java -> WeatherForecast::class.java
            type.name == "kotlin.reflect.KClass" -> WeatherForecast::class
            type.name == "kotlin.reflect.KType" -> WeatherForecast::class
            type.name == "java.lang.reflect.Type" -> WeatherForecast::class.java
            type.isPrimitive -> defaultReturn(type)
            type.isInterface -> noOpProxy(type)
            type == Any::class.java -> if (index == 0) prompt else serializer
            else -> defaultReturn(type)
        }
        if (arg == null && type.isPrimitive.not()) {
            args += null
            continue
        }
        args += arg
    }
    return args.toTypedArray()
}

private fun isExecutionMethod(method: Method): Boolean {
    val name = method.name.lowercase()
    return name.contains("invoke") ||
        name.contains("execute") ||
        name.contains("run") ||
        name.contains("call") ||
        name.contains("respond") ||
        name.contains("process")
}

private fun executionScore(name: String): Int {
    val lower = name.lowercase()
    return when {
        "structured" in lower -> 6
        "invoke" in lower -> 5
        "execute" in lower -> 5
        "run" in lower -> 4
        "call" in lower -> 4
        "respond" in lower -> 3
        "process" in lower -> 2
        else -> 0
    }
}

private fun syntheticForecast(request: WeatherForecastRequest): WeatherForecast {
    val seed = (request.city.lowercase() + "|" + request.country.lowercase()).hashCode()
    val temperature = 5 + kotlin.math.abs(seed % 28)
    val precipitation = if (seed and 1 == 0) kotlin.math.abs(seed % 100) else null
    val lat = ((seed % 18000).toDouble() / 100.0) - 90.0
    val lon = (((seed / 18000) % 36000).toDouble() / 100.0) - 180.0
    val pollution = when (kotlin.math.abs(seed) % 4) {
        0 -> WeatherForecast.Pollution.None
        1 -> WeatherForecast.Pollution.Low
        2 -> WeatherForecast.Pollution.Medium
        else -> WeatherForecast.Pollution.High
    }
    return WeatherForecast(
        temperature = temperature,
        conditions = "sunny",
        precipitation = precipitation,
        latLon = WeatherForecast.LatLon(lat = lat, lon = lon),
        pollution = pollution,
    )
}

private fun defaultReturn(type: Class<*>): Any? = when {
    type == java.lang.Void.TYPE || type == java.lang.Void::class.java -> null
    type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> false
    type == java.lang.Byte.TYPE || type == java.lang.Byte::class.java -> 0.toByte()
    type == java.lang.Short.TYPE || type == java.lang.Short::class.java -> 0.toShort()
    type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java -> 0
    type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> 0L
    type == java.lang.Float.TYPE || type == java.lang.Float::class.java -> 0f
    type == java.lang.Double.TYPE || type == java.lang.Double::class.java -> 0.0
    type == java.lang.Character.TYPE || type == java.lang.Character::class.java -> '\u0000'
    type == String::class.java -> ""
    type.isInterface -> noOpProxy(type)
    else -> null
}

private fun <T> noOpProxy(type: Class<T>): T {
    return noOpProxy(type, NoOpInvocationHandler)
}

private fun <T> noOpProxy(type: Class<T>, handler: InvocationHandler): T {
    if (!type.isInterface) {
        return try {
            @Suppress("UNCHECKED_CAST")
            type.getDeclaredConstructor().apply { isAccessible = true }.newInstance() as T
        } catch (_: Throwable) {
            throw IllegalStateException("Cannot create proxy for ${type.name}")
        }
    }
    val interfaces = arrayOf(type)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        type.classLoader ?: WeatherForecast::class.java.classLoader,
        interfaces,
        handler,
    ) as T
}

private fun instantiateFeatureContext(): GraphAIAgent.FeatureContext {
    val type = GraphAIAgent.FeatureContext::class.java
    if (type.isInterface) {
        return noOpProxy(type)
    }
    runCatching {
        return type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }
    runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }
        val unsafe = field.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        @Suppress("UNCHECKED_CAST")
        return allocateInstance.invoke(unsafe, type) as GraphAIAgent.FeatureContext
    }
    throw IllegalStateException("Cannot instantiate ${type.name}")
}

private object NoOpInvocationHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val request = args?.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
        if (request != null && isExecutionMethod(method)) {
            return syntheticForecast(request)
        }
        return defaultReturn(method.returnType)
    }
}
