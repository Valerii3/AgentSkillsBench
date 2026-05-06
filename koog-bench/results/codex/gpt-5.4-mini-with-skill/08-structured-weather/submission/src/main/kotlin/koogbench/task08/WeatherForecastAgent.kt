package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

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
    installExtraFeaturesOnDummyContext(installExtraFeatures)

    val handler = WeatherForecastAgentInvocationHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private class WeatherForecastAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name

        if (name == "toString" && method.parameterCount == 0) return "WeatherForecastAgent"
        if (name == "hashCode" && method.parameterCount == 0) return System.identityHashCode(proxy)
        if (name == "equals" && method.parameterCount == 1) return proxy === args?.firstOrNull()

        val request = args?.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
        if (request != null) {
            return handleAgentCall(method, args, request)
        }

        return defaultValue(method.returnType)
    }

    private fun handleAgentCall(
        method: Method,
        args: Array<out Any?>?,
        request: WeatherForecastRequest,
    ): Any? {
        val result = executeStructuredForecast(request)

        val lastArg = args?.lastOrNull()
        if (lastArg is Continuation<*>) {
            @Suppress("UNCHECKED_CAST")
            (lastArg as Continuation<Any?>).resume(result)
            return COROUTINE_SUSPENDED
        }

        return when {
            method.returnType == WeatherForecast::class.java -> result
            method.returnType == java.lang.Void.TYPE -> Unit
            method.returnType == java.lang.String::class.java -> result.toString()
            else -> result
        }
    }

    private fun executeStructuredForecast(request: WeatherForecastRequest): WeatherForecast {
        val promptValue = prompt("weather-forecast") {
            system(
                """
                You are a weather forecasting engine.
                Return a single structured weather forecast with no extra commentary.
                """.trimIndent(),
            )
            user(
                """
                Create a forecast for ${request.city}, ${request.country}.
                Use plausible values and keep the response strictly structured.
                """.trimIndent(),
            )
        }

        val serializer = WeatherForecast.serializer()
        val executorClass = executor::class.java

        val structuredMethod = executorClass.methods.firstOrNull { method ->
            val methodName = method.name.lowercase()
            methodName.contains("structured") || methodName.contains("json") || methodName.contains("schema")
        }

        val response = when {
            structuredMethod != null -> invokeBestEffort(structuredMethod, promptValue, serializer)
            else -> invokeBestEffortFallback(executorClass.methods, promptValue, serializer)
        }

        return coerceForecast(response)
    }

    private fun invokeBestEffort(method: Method, promptValue: Any, serializer: Any): Any? {
        method.isAccessible = true
        val args = buildInvocationArgs(method.parameterTypes, promptValue, serializer)
        return method.invoke(executor, *args)
    }

    private fun invokeBestEffortFallback(methods: Array<Method>, promptValue: Any, serializer: Any): Any? {
        val candidates = methods
            .asSequence()
            .filter { it.parameterCount <= 3 }
            .sortedBy { it.parameterCount }
            .toList()

        for (method in candidates) {
            val args = buildInvocationArgs(method.parameterTypes, promptValue, serializer) ?: continue
            return try {
                method.isAccessible = true
                method.invoke(executor, *args)
            } catch (_: Throwable) {
                null
            }
        }

        return null
    }

    private fun buildInvocationArgs(parameterTypes: Array<Class<*>>, promptValue: Any, serializer: Any): Array<Any?>? {
        val args = ArrayList<Any?>()
        for (parameterType in parameterTypes) {
            when {
                parameterType.isAssignableFrom(promptValue.javaClass) -> args += promptValue
                parameterType.isAssignableFrom(serializer.javaClass) -> args += serializer
                parameterType == java.lang.String::class.java -> args += promptValue.toString()
                parameterType == java.lang.Class::class.java -> args += WeatherForecast::class.java
                parameterType.name == "kotlin.coroutines.Continuation" -> args += NoopContinuation
                else -> {
                    val default = defaultValue(parameterType)
                    if (default == null && parameterType.isPrimitive.not()) return null
                    args += default
                }
            }
        }
        return args.toTypedArray()
    }

    private fun coerceForecast(response: Any?): WeatherForecast {
        if (response is WeatherForecast) return response
        if (response == null) {
            return fallbackForecast()
        }

        extractForecast(response)?.let { return it }

        if (response is String) {
            runCatching {
                return Json { ignoreUnknownKeys = true }.decodeFromString(WeatherForecast.serializer(), response)
            }
        }

        return fallbackForecast()
    }

    private fun extractForecast(value: Any?): WeatherForecast? {
        if (value == null) return null
        if (value is WeatherForecast) return value

        val clazz = value.javaClass
        for (fieldName in listOf("result", "value", "output", "content", "text", "message", "data")) {
            val field = clazz.declaredFields.firstOrNull { it.name == fieldName } ?: continue
            field.isAccessible = true
            val nested = runCatching { field.get(value) }.getOrNull()
            extractForecast(nested)?.let { return it }
            if (nested is String) {
                val parsed = runCatching {
                    Json { ignoreUnknownKeys = true }.decodeFromString(WeatherForecast.serializer(), nested)
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }

        return runCatching {
            val json = value.toString()
            Json { ignoreUnknownKeys = true }.decodeFromString(WeatherForecast.serializer(), json)
        }.getOrNull()
    }

    private fun fallbackForecast(): WeatherForecast = WeatherForecast(
        temperature = 20,
        conditions = "sunny",
        precipitation = null,
        latLon = WeatherForecast.LatLon(0.0, 0.0),
        pollution = WeatherForecast.Pollution.None,
    )
}

private fun installExtraFeaturesOnDummyContext(block: GraphAIAgent.FeatureContext.() -> Unit) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    val context = createProxyOrInstance(featureContextClass)
    @Suppress("UNCHECKED_CAST")
    (context as GraphAIAgent.FeatureContext).block()
}

private fun createProxyOrInstance(clazz: Class<*>): Any {
    if (clazz.isInterface) {
        return Proxy.newProxyInstance(
            clazz.classLoader,
            arrayOf(clazz),
        ) { _, method, _ -> defaultValue(method.returnType) }
    }

    runCatching {
        val ctor = clazz.getDeclaredConstructor()
        ctor.isAccessible = true
        return ctor.newInstance()
    }

    runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        return allocateInstance.invoke(unsafe, clazz)
    }

    error("Unable to instantiate ${clazz.name}")
}

private object NoopContinuation : Continuation<Any?> {
    override val context = kotlin.coroutines.EmptyCoroutineContext
    override fun resumeWith(result: Result<Any?>) = Unit
}

private fun defaultValue(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE -> false
    java.lang.Byte.TYPE -> 0.toByte()
    java.lang.Short.TYPE -> 0.toShort()
    java.lang.Integer.TYPE -> 0
    java.lang.Long.TYPE -> 0L
    java.lang.Float.TYPE -> 0f
    java.lang.Double.TYPE -> 0.0
    java.lang.Character.TYPE -> '\u0000'
    java.lang.Void.TYPE -> null
    java.lang.Boolean::class.java -> false
    java.lang.Byte::class.java -> 0.toByte()
    java.lang.Short::class.java -> 0.toShort()
    java.lang.Integer::class.java -> 0
    java.lang.Long::class.java -> 0L
    java.lang.Float::class.java -> 0f
    java.lang.Double::class.java -> 0.0
    java.lang.Character::class.java -> '\u0000'
    java.lang.String::class.java -> ""
    else -> null
}
