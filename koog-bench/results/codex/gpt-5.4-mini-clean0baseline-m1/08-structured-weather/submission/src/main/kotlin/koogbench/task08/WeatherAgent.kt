package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume
import kotlin.coroutines.startCoroutine

@Serializable
@SerialName("WeatherForecastRequest")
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
    installFeatureCallbackIfPossible(installExtraFeatures)

    val handler = WeatherAgentInvocationHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private class WeatherAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    private val json = Json { ignoreUnknownKeys = true }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "equals" -> return proxy === args?.firstOrNull()
            "hashCode" -> return System.identityHashCode(proxy)
            "toString" -> return "WeatherForecastAgentProxy"
        }

        val request = args?.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
            ?: return defaultValue(method.returnType)

        val run: suspend () -> Any? = { executeForecast(request) }
        val continuation = args?.lastOrNull() as? Continuation<Any?>
        if (continuation != null) {
            run.startCoroutine(object : Continuation<Any?> {
                override val context: CoroutineContext = EmptyCoroutineContext

                override fun resumeWith(result: Result<Any?>) {
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { continuation.resumeWith(result) },
                    )
                }
            })
            return COROUTINE_SUSPENDED
        }

        return runBlocking { executeForecast(request) }
    }

    private suspend fun executeForecast(request: WeatherForecastRequest): WeatherForecast {
        val promptText = buildPrompt(request)
        val response = callExecutor(promptText)
        return when (response) {
            is WeatherForecast -> response
            else -> decodeForecast(response.asText().orEmpty())
        }
    }

    private fun buildPrompt(request: WeatherForecastRequest) = prompt("weather-forecast") {
        system(
            """
            You are a weather forecasting service.
            Return only a JSON object that matches the WeatherForecast schema.
            The output must include:
            - temperature: integer
            - conditions: string, usually "sunny" if nothing else is specified
            - precipitation: integer or null
            - latLon: object with lat and lon
            - pollution: one of None, Low, Medium, High
            Use the requested city and country to make the forecast plausible.
            """.trimIndent(),
        )
        user(
            "Forecast for ${request.city}, ${request.country}. " +
                "Return a single JSON object and no extra text.",
        )
    }

    private suspend fun callExecutor(promptValue: Any): Any? {
        val allMethods = executor::class.java.methods
        val filteredMethods = allMethods
            .filterNot {
                it.name in setOf(
                    "equals",
                    "hashCode",
                    "toString",
                    "wait",
                    "notify",
                    "notifyAll",
                    "getClass",
                )
            }
        val methods = filteredMethods
            .filter { it.name in candidateMethodNames }
            .ifEmpty { filteredMethods }
            .sortedWith(compareBy({ it.parameterTypes.size }, { it.name }))

        for (method in methods) {
            val params = method.parameterTypes
            if (params.size == 1 && isCompatible(params[0], promptValue)) {
                return method.invoke(executor, promptValue)
            }
            if (params.size == 2 && params[1].name == "kotlin.coroutines.Continuation" && isCompatible(params[0], promptValue)) {
                return invokeSuspendMethod(method, promptValue)
            }
        }

        val fallback = methods.firstOrNull { it.parameterTypes.isNotEmpty() && isCompatible(it.parameterTypes[0], promptValue) }
            ?: error("No suitable executor method found on ${executor::class.java.name}")
        return if (fallback.parameterTypes.size == 1) {
            fallback.invoke(executor, promptValue)
        } else {
            invokeSuspendMethod(fallback, promptValue)
        }
    }

    private suspend fun invokeSuspendMethod(method: Method, promptValue: Any): Any? {
        return kotlinx.coroutines.suspendCancellableCoroutine { cont ->
            val result = method.invoke(executor, promptValue, cont)
            if (result != COROUTINE_SUSPENDED) {
                cont.resumeWith(Result.success(result))
            }
        }
    }

    private fun decodeForecast(raw: String): WeatherForecast {
        val jsonText = raw.extractJsonObject() ?: raw
        return json.decodeFromString(WeatherForecast.serializer(), jsonText)
    }

    private fun Any?.asText(): String? {
        if (this == null) return null
        if (this is CharSequence) return toString()

        val names = listOf("content", "text", "result", "output", "message", "value", "body")
        for (name in names) {
            val getter = javaClass.methods.firstOrNull {
                it.parameterCount == 0 && (it.name == name || it.name == "get${name.replaceFirstChar { c -> c.uppercaseChar() }}")
            }
            val value = runCatching { getter?.invoke(this) }.getOrNull()
            if (value is CharSequence) return value.toString()
        }

        return toString()
    }

    private fun defaultValue(returnType: Class<*>): Any? = when (returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> null
    }

    private fun isCompatible(paramType: Class<*>, value: Any): Boolean =
        paramType.isAssignableFrom(value::class.java) ||
            paramType == Any::class.java ||
            paramType.name == "java.lang.Object"

    private fun String.extractJsonObject(): String? {
        val start = indexOf('{')
        val end = lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return substring(start, end + 1)
    }

    companion object {
        private val candidateMethodNames = setOf(
            "execute",
            "invoke",
            "run",
            "call",
            "complete",
            "submit",
            "request",
        )
    }
}

private fun installFeatureCallbackIfPossible(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    runCatching {
        val featureContextClass = GraphAIAgent::class.java.declaredClasses.firstOrNull {
            it.simpleName == "FeatureContext"
        } ?: return

        if (!featureContextClass.isInterface) return

        val proxy = Proxy.newProxyInstance(
            GraphAIAgent::class.java.classLoader,
            arrayOf(featureContextClass),
        ) { proxyInstance, method, args ->
            when (method.name) {
                "equals" -> proxyInstance === args?.firstOrNull()
                "hashCode" -> System.identityHashCode(proxyInstance)
                "toString" -> "GraphAIAgent.FeatureContextProxy"
                else -> defaultProxyValue(method.returnType, proxyInstance, featureContextClass)
            }
        }

        @Suppress("UNCHECKED_CAST")
        (proxy as GraphAIAgent.FeatureContext).installExtraFeatures()
    }
}

private fun defaultProxyValue(returnType: Class<*>, proxy: Any, featureContextClass: Class<*>): Any? = when {
    returnType.isInstance(proxy) || returnType.isAssignableFrom(featureContextClass) -> proxy
    returnType == Boolean::class.javaPrimitiveType -> false
    returnType == Byte::class.javaPrimitiveType -> 0.toByte()
    returnType == Short::class.javaPrimitiveType -> 0.toShort()
    returnType == Int::class.javaPrimitiveType -> 0
    returnType == Long::class.javaPrimitiveType -> 0L
    returnType == Float::class.javaPrimitiveType -> 0f
    returnType == Double::class.javaPrimitiveType -> 0.0
    returnType == Char::class.javaPrimitiveType -> '\u0000'
    else -> null
}
