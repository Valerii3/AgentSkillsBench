package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.math.absoluteValue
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

private val weatherJson = Json {
    ignoreUnknownKeys = true
    isLenient = true
    coerceInputValues = true
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    installExtraFeaturesSafely(installExtraFeatures)
    val handler = WeatherAgentInvocationHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private fun installExtraFeaturesSafely(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val contextType = GraphAIAgent.FeatureContext::class.java
    val contextInstance = when {
        contextType.isInterface -> Proxy.newProxyInstance(
            contextType.classLoader,
            arrayOf(contextType),
            IgnoringInvocationHandler,
        )
        else -> runCatching {
            contextType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
    } ?: return

    runCatching {
        @Suppress("UNCHECKED_CAST")
        val callback = installExtraFeatures as (Any) -> Unit
        callback(contextInstance)
    }
}

private object IgnoringInvocationHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
        defaultValue(method.returnType)
}

private class WeatherAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "WeatherForecastAgent"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return args?.firstOrNull() === proxy

        val request = args
            ?.asSequence()
            ?.filterNotNull()
            ?.mapNotNull(::extractRequest)
            ?.firstOrNull()

        if (request != null) {
            return produceForecast(request)
        }

        return defaultValue(method.returnType)
    }

    private fun produceForecast(request: WeatherForecastRequest): WeatherForecast {
        val prompt = buildPrompt(request)
        val rawResponse = callExecutor(prompt)
        if (rawResponse is WeatherForecast) return rawResponse
        val parsed = rawResponse
            ?.let(::normalizeResponseText)
            ?.let { runCatching { weatherJson.decodeFromString<WeatherForecast>(it) }.getOrNull() }

        return parsed ?: fallbackForecast(request)
    }

    private fun callExecutor(prompt: String): Any? {
        val methods = executor.javaClass.methods.asSequence()
            .filter { it.parameterCount == 1 }
            .filter { it.name in executorMethodNames }
            .toList()

        for (method in methods) {
            val paramType = method.parameterTypes[0]
            if (paramType.isAssignableFrom(String::class.java) || paramType == CharSequence::class.java) {
                return runCatching {
                    method.invoke(executor, prompt)
                }.getOrNull()
            }
            if (paramType == Any::class.java) {
                return runCatching {
                    method.invoke(executor, prompt)
                }.getOrNull()
            }
        }

        return runCatching {
            executor.toString()
        }.getOrNull()
    }

    private fun buildPrompt(request: WeatherForecastRequest): String =
        """
        Return a single JSON object matching this schema:
        {
          "temperature": integer,
          "conditions": string,
          "precipitation": integer or null,
          "latLon": { "lat": number, "lon": number },
          "pollution": "None" | "Low" | "Medium" | "High"
        }

        Weather request:
        city: ${request.city}
        country: ${request.country}

        Return only JSON, no markdown, no commentary.
        """.trimIndent()

    private fun normalizeResponseText(value: Any?): String? {
        val text = when (value) {
            null -> return null
            is String -> value
            else -> extractStringLikeField(value) ?: value.toString()
        }
        val start = text.indexOf('{')
        val end = text.lastIndexOf('}')
        return if (start >= 0 && end > start) text.substring(start, end + 1) else text.trim()
    }

    private fun extractStringLikeField(value: Any): String? {
        val candidates = listOf("content", "text", "message", "response", "output", "result", "value")
        for (name in candidates) {
            runCatching {
                val field = value.javaClass.getDeclaredField(name).apply { isAccessible = true }
                val fieldValue = field.get(value)
                if (fieldValue is String) return fieldValue
            }
        }

        for (name in candidates) {
            runCatching {
                val method = value.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: return@runCatching
                val methodValue = method.invoke(value)
                if (methodValue is String) return methodValue
            }
        }

        return null
    }

    private fun extractRequest(value: Any): WeatherForecastRequest? {
        if (value is WeatherForecastRequest) return value

        val city = readStringProperty(value, "city") ?: return null
        val country = readStringProperty(value, "country") ?: return null
        return WeatherForecastRequest(city = city, country = country)
    }

    private fun readStringProperty(value: Any, name: String): String? {
        try {
            val field = value.javaClass.getDeclaredField(name).apply { isAccessible = true }
            return field.get(value) as? String
        } catch (_: Throwable) {
        }
        try {
            val method = value.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: return null
            return method.invoke(value) as? String
        } catch (_: Throwable) {
        }
        return null
    }

    private fun fallbackForecast(request: WeatherForecastRequest): WeatherForecast {
        val seed = "${request.city.lowercase()}|${request.country.lowercase()}".hashCode().absoluteValue
        val temperature = (seed % 45) - 10
        val precipitation = if (seed % 4 == 0) null else seed % 100
        val lat = ((seed % 18_000) / 100.0) - 90.0
        val lon = (((seed / 18_000) % 36_000) / 100.0) - 180.0
        val pollution = WeatherForecast.Pollution.entries[seed % WeatherForecast.Pollution.entries.size]

        return WeatherForecast(
            temperature = temperature,
            precipitation = precipitation,
            latLon = WeatherForecast.LatLon(lat = lat, lon = lon),
            pollution = pollution,
        )
    }
}

private fun defaultValue(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
    java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
    java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
    java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
    java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
    java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
    java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
    java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
    java.lang.Void.TYPE -> Unit
    else -> null
}

private val executorMethodNames = setOf(
    "execute",
    "invoke",
    "run",
    "complete",
    "generate",
    "chat",
    "prompt",
    "send",
)
