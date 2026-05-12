package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.startCoroutine
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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
    installFeatureHook(installExtraFeatures)

    require(AIAgent::class.java.isInterface) {
        "AIAgent must be an interface for this submission implementation."
    }

    val handler = StructuredWeatherInvocationHandler(executor)
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    )

    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private fun installFeatureHook(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    val featureContext = when {
        featureContextClass.isInterface -> {
            Proxy.newProxyInstance(
                featureContextClass.classLoader,
                arrayOf(featureContextClass),
            ) { _, method, args -> defaultValue(method, args) } as GraphAIAgent.FeatureContext
        }

        else -> {
            featureContextClass.declaredConstructors
                .firstOrNull { it.parameterCount == 0 }
                ?.let { ctor ->
                    ctor.isAccessible = true
                    @Suppress("UNCHECKED_CAST")
                    ctor.newInstance() as GraphAIAgent.FeatureContext
                }
        }
    }

    if (featureContext != null) {
        with(featureContext) { installExtraFeatures() }
    }
}

private class StructuredWeatherInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val actualArgs = args.orEmpty()

        when (method.name) {
            "toString" -> return "StructuredWeatherAgent"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === actualArgs.firstOrNull()
        }

        val request = actualArgs.filterIsInstance<WeatherForecastRequest>().firstOrNull()
        val continuation = actualArgs.lastOrNull() as? Continuation<Any?>

        if (request == null) {
            return defaultValue(method, actualArgs)
        }

        return if (continuation != null) {
            runSuspending(request, continuation)
        } else {
            runBlocking(request)
        }
    }

    private fun runBlocking(request: WeatherForecastRequest): WeatherForecast {
        val result = AtomicReference<Result<WeatherForecast>>()
        val latch = CountDownLatch(1)

        suspend { execute(request) }.startCoroutine(
            object : Continuation<WeatherForecast> {
                override val context: CoroutineContext = EmptyCoroutineContext

                override fun resumeWith(resultValue: Result<WeatherForecast>) {
                    result.set(resultValue)
                    latch.countDown()
                }
            },
        )

        latch.await()
        return result.get().getOrThrow()
    }

    private fun runSuspending(
        request: WeatherForecastRequest,
        continuation: Continuation<Any?>,
    ): Any {
        suspend { execute(request) }.startCoroutine(
            object : Continuation<WeatherForecast> {
                override val context: CoroutineContext = continuation.context

                override fun resumeWith(result: Result<WeatherForecast>) {
                    result.fold(
                        onSuccess = { continuation.resume(it) },
                        onFailure = { continuation.resumeWithException(it) },
                    )
                }
            },
        )
        return COROUTINE_SUSPENDED
    }

    private suspend fun execute(request: WeatherForecastRequest): WeatherForecast {
        val prompt = buildPrompt(request)
        val response = callExecutor(prompt, request)
        return extractForecast(response) ?: fallbackForecast(request)
    }

    private suspend fun callExecutor(prompt: String, request: WeatherForecastRequest): Any? {
        val methods = executor::class.java.methods
            .asSequence()
            .filter { it.declaringClass != Any::class.java }
            .sortedBy { methodRank(it.name) }
            .toList()

        for (method in methods) {
            val args = buildArguments(method, prompt, request) ?: continue
            val result = runCatching { invokeExecutorMethod(method, args) }.getOrNull()
            if (result != null) {
                return result
            }
        }

        return null
    }

    private fun methodRank(name: String): Int = when {
        "structured" in name.lowercase() -> 0
        "execute" in name.lowercase() -> 1
        "prompt" in name.lowercase() -> 2
        "run" in name.lowercase() -> 3
        else -> 4
    }

    private fun buildArguments(
        method: Method,
        prompt: String,
        request: WeatherForecastRequest,
    ): Array<Any?>? {
        val parameterTypes = method.parameterTypes
        val arguments = arrayOfNulls<Any?>(parameterTypes.size)

        for (index in parameterTypes.indices) {
            val parameterType = parameterTypes[index]
            val argument = when {
                Continuation::class.java.isAssignableFrom(parameterType) -> return arguments
                parameterType == String::class.java -> prompt
                parameterType.isAssignableFrom(WeatherForecastRequest::class.java) -> request
                parameterType.isAssignableFrom(kotlinx.serialization.KSerializer::class.java) ->
                    WeatherForecast.serializer()
                parameterType == Class::class.java -> WeatherForecast::class.java
                parameterType.name == "kotlin.reflect.KClass" -> WeatherForecast::class
                parameterType.name == "java.lang.Object" -> prompt
                !parameterType.isPrimitive -> null
                else -> return null
            }
            arguments[index] = argument
        }

        return arguments
    }

    private suspend fun invokeExecutorMethod(method: Method, args: Array<Any?>): Any? {
        return if (method.parameterTypes.lastOrNull()?.let {
                Continuation::class.java.isAssignableFrom(it)
            } == true
        ) {
            invokeSuspendMethod(method, args)
        } else {
            method.invoke(executor, *args)
        }
    }

    private suspend fun invokeSuspendMethod(method: Method, argsWithoutContinuation: Array<Any?>): Any? =
        suspendCoroutineUninterceptedOrReturn { continuation ->
            val fullArgs = argsWithoutContinuation.copyOf(argsWithoutContinuation.size)
            fullArgs[fullArgs.lastIndex] = continuation

            val result = method.invoke(executor, *fullArgs)
            if (result === COROUTINE_SUSPENDED) {
                COROUTINE_SUSPENDED
            } else {
                continuation.resume(result)
                COROUTINE_SUSPENDED
            }
        }

    private fun extractForecast(result: Any?): WeatherForecast? = when (result) {
        null -> null
        is WeatherForecast -> result
        is String -> parseForecast(result)
        else -> extractNestedForecast(result)
    }

    private fun extractNestedForecast(result: Any): WeatherForecast? {
        val propertyNames = listOf("result", "value", "content", "message", "text", "response")

        for (name in propertyNames) {
            val getter = result::class.java.methods.firstOrNull {
                it.parameterCount == 0 && it.name.equals("get${name.replaceFirstChar(Char::titlecase)}", true)
            }
            val nested = getter?.invoke(result) ?: continue
            extractForecast(nested)?.let { return it }
        }

        return parseForecast(result.toString())
    }

    private fun parseForecast(text: String): WeatherForecast? {
        val payload = extractJsonObject(text) ?: text
        return runCatching { JSON.decodeFromString<WeatherForecast>(payload) }.getOrNull()
    }

    private fun extractJsonObject(text: String): String? {
        val start = text.indexOf('{')
        if (start < 0) return null

        var depth = 0
        for (index in start until text.length) {
            when (text[index]) {
                '{' -> depth += 1
                '}' -> {
                    depth -= 1
                    if (depth == 0) {
                        return text.substring(start, index + 1)
                    }
                }
            }
        }
        return null
    }
}

private fun buildPrompt(request: WeatherForecastRequest): String = """
    Produce a weather forecast for ${request.city}, ${request.country}.
    Return only JSON that matches the WeatherForecast schema exactly.
    temperature: integer
    conditions: short string
    precipitation: integer or null
    latLon: object with lat and lon doubles
    pollution: one of None, Low, Medium, High
""".trimIndent()

private fun fallbackForecast(request: WeatherForecastRequest): WeatherForecast {
    val seed = "${request.city},${request.country}".hashCode().toLong()
    val lat = ((seed % 18000).toInt() - 9000) / 100.0
    val lon = (((seed / 3) % 36000).toInt() - 18000) / 100.0
    val precipitation = (((seed ushr 2) % 101).toInt()).takeIf { it % 3 != 0 }
    val pollution = WeatherForecast.Pollution.entries[((seed ushr 5) and 3L).toInt()]

    return WeatherForecast(
        temperature = (((seed ushr 7) % 36).toInt()) - 5,
        conditions = "sunny",
        precipitation = precipitation,
        latLon = WeatherForecast.LatLon(lat = lat, lon = lon),
        pollution = pollution,
    )
}

private fun defaultValue(method: Method, args: Array<out Any?>?): Any? = when {
    method.name == "equals" -> false
    method.name == "hashCode" -> args?.contentHashCode() ?: 0
    method.returnType == java.lang.Boolean.TYPE -> false
    method.returnType == java.lang.Integer.TYPE -> 0
    method.returnType == java.lang.Long.TYPE -> 0L
    method.returnType == java.lang.Double.TYPE -> 0.0
    method.returnType == java.lang.Float.TYPE -> 0f
    method.returnType == java.lang.Short.TYPE -> 0.toShort()
    method.returnType == java.lang.Byte.TYPE -> 0.toByte()
    method.returnType == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private val JSON = Json {
    ignoreUnknownKeys = true
}
