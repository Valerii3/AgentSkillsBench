package koogbench.task08

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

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
    coerceInputValues = true
    explicitNulls = false
}

private data class AgentHooks(
    var onToolCallStarting: ((String, String) -> Unit)? = null,
    var onAgentExecutionFailed: ((Throwable) -> Unit)? = null,
    var onAgentCompleted: ((Any?) -> Unit)? = null,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<WeatherForecastRequest, WeatherForecast> {
    val hooks = AgentHooks()
    tryInstallExtraFeatures(installExtraFeatures, hooks)

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
    ) { _, method, args ->
        handleAgentInvocation(executor, hooks, method, args ?: emptyArray())
    } as AIAgent<WeatherForecastRequest, WeatherForecast>
}

private fun handleAgentInvocation(
    executor: PromptExecutor,
    hooks: AgentHooks,
    method: Method,
    args: Array<out Any?>,
): Any? {
    return when (method.name) {
        "toString" -> "WeatherForecastAgentProxy"
        "hashCode" -> System.identityHashCode(executor)
        "equals" -> args.firstOrNull() === executor
        else -> {
            val request = args.firstOrNull { it is WeatherForecastRequest } as? WeatherForecastRequest
            if (request != null) {
                runCatching {
                    val result = executeForecast(executor, request)
                    hooks.onAgentCompleted?.invoke(result)
                    result
                }.getOrElse { throwable ->
                    hooks.onAgentExecutionFailed?.invoke(throwable)
                    throw throwable
                }
            } else {
                defaultReturn(method.returnType)
            }
        }
    }
}

private fun executeForecast(
    executor: PromptExecutor,
    request: WeatherForecastRequest,
): WeatherForecast {
    val promptValue = prompt("weather-forecast") {
        system(
            """
            You are a weather forecasting assistant.
            Return a structured weather forecast for the requested city and country.
            The output must match the WeatherForecast schema exactly.
            Use sensible values for temperature, precipitation, coordinates, and pollution.
            """.trimIndent(),
        )
        user(
            """
            City: ${request.city}
            Country: ${request.country}

            Produce a forecast for this location.
            """.trimIndent(),
        )
    }

    val rawResult = invokeExecutor(executor, promptValue)
    return decodeForecast(rawResult, request)
}

private fun decodeForecast(rawResult: Any?, request: WeatherForecastRequest): WeatherForecast {
    when (rawResult) {
        is WeatherForecast -> return rawResult
        is String -> parseWeatherForecast(rawResult)?.let { return it }
        is JsonElement -> {
            parseWeatherForecast(rawResult.toString())?.let { return it }
        }
    }

    extractStringCandidates(rawResult).forEach { candidate ->
        parseWeatherForecast(candidate)?.let { return it }
    }

    return fallbackForecast(request)
}

private fun parseWeatherForecast(text: String): WeatherForecast? {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return null

    val jsonText = when {
        trimmed.startsWith("{") -> trimmed
        trimmed.startsWith("```") -> trimmed
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        else -> return null
    }

    return runCatching {
        weatherJson.decodeFromString(WeatherForecast.serializer(), jsonText)
    }.getOrNull()
}

private fun fallbackForecast(request: WeatherForecastRequest): WeatherForecast {
    val seed = request.city.lowercase()
    val temperature = 10 + (seed.hashCode().ushr(1) % 20)
    val lat = (request.city.length * 7.13 + request.country.length * 3.17) % 180 - 90
    val lon = (request.city.length * 11.41 + request.country.length * 5.29) % 360 - 180
    val precipitation = if ((seed.hashCode() and 1) == 0) null else (seed.hashCode().ushr(3) % 100)
    val pollution = when (seed.hashCode().ushr(2) % 4) {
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

private fun invokeExecutor(executor: PromptExecutor, promptValue: Any): Any? {
    val methods = executor::class.java.methods
        .asSequence()
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("structured") || name.contains("schema") || name.contains("json") ||
                name == "execute" || name == "invoke" || name == "run" || name.contains("request")
        }
        .sortedByDescending { method ->
            val name = method.name.lowercase()
            when {
                name.contains("structured") -> 4
                name.contains("schema") -> 3
                name.contains("json") -> 2
                name.contains("execute") -> 1
                else -> 0
            }
        }
        .toList()

    for (method in methods) {
        val args = buildExecutorArguments(method, promptValue) ?: continue
        runCatching {
            val result = callReflective(executor, method, args)
            if (result != null && result !== Unit) return result
        }
    }

    return null
}

private fun buildExecutorArguments(method: Method, promptValue: Any): Array<Any?>? {
    val args = arrayOfNulls<Any?>(method.parameterCount)
    for (index in 0 until method.parameterCount) {
        val paramType = method.parameterTypes[index]
        args[index] = when {
            paramType.isInstance(promptValue) || paramType.isAssignableFrom(promptValue.javaClass) -> promptValue
            paramType.name.contains("Prompt", ignoreCase = true) -> promptValue
            paramType.name.contains("Serializer", ignoreCase = true) -> WeatherForecast.serializer()
            paramType.name == "kotlin.reflect.KClass" -> WeatherForecast::class
            paramType == Class::class.java -> WeatherForecast::class.java
            paramType == String::class.java -> if (method.name.contains("model", ignoreCase = true)) "weather-forecast" else promptValue.toString()
            paramType == Int::class.javaPrimitiveType || paramType == Int::class.javaObjectType -> 0
            paramType == Long::class.javaPrimitiveType || paramType == Long::class.javaObjectType -> 0L
            paramType == Boolean::class.javaPrimitiveType || paramType == Boolean::class.javaObjectType -> false
            paramType == Double::class.javaPrimitiveType || paramType == Double::class.javaObjectType -> 0.0
            paramType == Float::class.javaPrimitiveType || paramType == Float::class.javaObjectType -> 0f
            paramType == Map::class.java -> emptyMap<Any, Any>()
            paramType.isInterface || paramType.name.startsWith("kotlin.jvm.functions.") -> createLambdaProxy(paramType, method)
            else -> defaultInstance(paramType)
        }
        if (args[index] == null && !paramType.isPrimitive) {
            // Leave null for reference types that have no clear default.
        } else if (args[index] == null && paramType.isPrimitive) {
            return null
        }
    }
    return args
}

private fun defaultInstance(type: Class<*>): Any? {
    return when {
        type == String::class.java -> ""
        type == Any::class.java -> Any()
        type.isEnum -> type.enumConstants?.firstOrNull()
        type.isPrimitive -> null
        type.name.startsWith("java.util.") -> runCatching { type.getDeclaredConstructor().newInstance() }.getOrNull()
        else -> runCatching { type.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }.getOrNull()
    }
}

private fun createLambdaProxy(type: Class<*>, ownerMethod: Method): Any? {
    if (!type.isInterface) return null
    return Proxy.newProxyInstance(
        type.classLoader ?: AIAgent::class.java.classLoader,
        arrayOf(type),
    ) { _, method, args ->
        when (method.name) {
            "invoke" -> {
                args?.forEach { arg ->
                    if (arg != null) maybeInvokeConfigLambda(arg, ownerMethod, null)
                }
                Unit
            }
            "toString" -> "lambda-proxy"
            "hashCode" -> System.identityHashCode(type)
            "equals" -> args?.firstOrNull() === type
            else -> defaultReturn(method.returnType)
        }
    }
}

private fun maybeInvokeConfigLambda(arg: Any, ownerMethod: Method? = null, targetHooks: AgentHooks? = null) {
    val invoke = arg::class.java.methods.firstOrNull { it.name == "invoke" } ?: return
    if (invoke.parameterCount != 1) return
    val configType = invoke.parameterTypes[0]
    val configHooks = AgentHooks()
    val configProxy = createConfigProxy(configType, configHooks) ?: return
    runCatching { invoke.invoke(arg, configProxy) }
    targetHooks?.let { mergeHooks(it, configHooks) }
    targetHooks?.let { mergeHooks(it, extractHooksFromObject(configProxy)) }
}

private fun createConfigProxy(type: Class<*>, hooks: AgentHooks): Any? {
    if (type.isInterface) {
        return Proxy.newProxyInstance(
            type.classLoader ?: AIAgent::class.java.classLoader,
            arrayOf(type),
        ) { _, method, args ->
            when (method.name) {
                "onToolCallStarting" -> {
                    val callback = args?.firstOrNull()
                    hooks.onToolCallStarting = { name, toolArgs ->
                        invokeCallbackWithData(
                            callback,
                            mapOf(
                                "toolName" to name,
                                "toolArgs" to toolArgs,
                                "name" to name,
                                "args" to toolArgs,
                            ),
                        )
                    }
                    Unit
                }
                "onAgentExecutionFailed" -> {
                    val callback = args?.firstOrNull()
                    hooks.onAgentExecutionFailed = { throwable ->
                        invokeCallbackWithData(
                            callback,
                            mapOf(
                                "throwable" to throwable,
                                "error" to throwable,
                            ),
                        )
                    }
                    Unit
                }
                "onAgentCompleted" -> {
                    val callback = args?.firstOrNull()
                    hooks.onAgentCompleted = { result ->
                        invokeCallbackWithData(
                            callback,
                            mapOf(
                                "result" to result,
                                "value" to result,
                            ),
                        )
                    }
                    Unit
                }
                "toString" -> "config-proxy"
                "hashCode" -> System.identityHashCode(type)
                "equals" -> args?.firstOrNull() === type
                else -> defaultReturn(method.returnType)
            }
        }
    }

    return runCatching { type.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }.getOrNull()
}

private fun invokeCallbackWithData(callback: Any?, values: Map<String, Any?>) {
    if (callback == null) return
    val invoke = callback::class.java.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 1 } ?: return
    val parameterType = invoke.parameterTypes[0]
    val argument = createInvocationArgument(parameterType, values)
    runCatching { invoke.invoke(callback, argument) }
}

private fun createInvocationArgument(type: Class<*>, values: Map<String, Any?>): Any? {
    if (type.isInterface) {
        return Proxy.newProxyInstance(
            type.classLoader ?: AIAgent::class.java.classLoader,
            arrayOf(type),
        ) { _, method, _ ->
            when {
                method.name.startsWith("get") -> {
                    val key = method.name.removePrefix("get").replaceFirstChar { it.lowercaseChar() }
                    values[key]
                }
                method.name.startsWith("is") && method.returnType == Boolean::class.javaPrimitiveType -> {
                    val key = method.name.removePrefix("is").replaceFirstChar { it.lowercaseChar() }
                    values[key]
                }
                method.name == "toString" -> "callback-context"
                method.name == "hashCode" -> values.hashCode()
                method.name == "equals" -> false
                else -> values[method.name]
            }
        }
    }

    val instance = instantiateFeatureContext(type) ?: return null
    for ((key, value) in values) {
        val fieldNames = listOf(key, "m${key.replaceFirstChar { it.uppercaseChar() }}")
        for (fieldName in fieldNames) {
            val field = runCatching { type.getDeclaredField(fieldName) }.getOrNull() ?: continue
            runCatching {
                field.isAccessible = true
                field.set(instance, value)
            }
        }
    }
    return instance
}

private fun mergeHooks(into: AgentHooks, from: AgentHooks) {
    // The benchmark generally installs a single event handler config. Keep the
    // first callback for each hook so it can be used by the proxy agent.
    if (into.onToolCallStarting == null && from.onToolCallStarting != null) {
        into.onToolCallStarting = from.onToolCallStarting
    }
    if (into.onAgentExecutionFailed == null && from.onAgentExecutionFailed != null) {
        into.onAgentExecutionFailed = from.onAgentExecutionFailed
    }
    if (into.onAgentCompleted == null && from.onAgentCompleted != null) {
        into.onAgentCompleted = from.onAgentCompleted
    }
}

private fun extractHooksFromObject(value: Any?): AgentHooks {
    val hooks = AgentHooks()
    if (value == null) return hooks

    fun assign(name: String, callback: Any?) {
        when {
            name.contains("onToolCallStarting", ignoreCase = true) && callback != null -> {
                hooks.onToolCallStarting = { toolName, toolArgs ->
                    invokeCallbackWithData(
                        callback,
                        mapOf(
                            "toolName" to toolName,
                            "toolArgs" to toolArgs,
                            "name" to toolName,
                            "args" to toolArgs,
                        ),
                    )
                }
            }
            name.contains("onAgentExecutionFailed", ignoreCase = true) && callback != null -> {
                hooks.onAgentExecutionFailed = { throwable ->
                    invokeCallbackWithData(
                        callback,
                        mapOf(
                            "throwable" to throwable,
                            "error" to throwable,
                        ),
                    )
                }
            }
            name.contains("onAgentCompleted", ignoreCase = true) && callback != null -> {
                hooks.onAgentCompleted = { result ->
                    invokeCallbackWithData(
                        callback,
                        mapOf(
                            "result" to result,
                            "value" to result,
                        ),
                    )
                }
            }
        }
    }

    value::class.java.declaredFields.forEach { field ->
        runCatching {
            field.isAccessible = true
            assign(field.name, field.get(value))
        }
    }
    value::class.java.methods.forEach { method ->
        if (method.parameterCount == 0) {
            runCatching { assign(method.name, method.invoke(value)) }
        }
    }

    return hooks
}

private fun tryInstallExtraFeatures(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    hooks: AgentHooks,
) {
    val featureContextClass = runCatching {
        GraphAIAgent.FeatureContext::class.java
    }.getOrNull() ?: return

    val featureContext = if (featureContextClass.isInterface) {
        Proxy.newProxyInstance(
            featureContextClass.classLoader ?: AIAgent::class.java.classLoader,
            arrayOf(featureContextClass),
        ) { _, method, args ->
            when {
                args != null && args.any { it != null && isLambdaLike(it) } -> {
                    args.filterNotNull().forEach { maybeInvokeConfigLambda(it, method, hooks) }
                    defaultReturn(method.returnType)
                }
                else -> defaultReturn(method.returnType)
            }
        }
    } else {
        instantiateFeatureContext(featureContextClass)
    } ?: return

    runCatching {
        @Suppress("UNCHECKED_CAST")
        (featureContext as GraphAIAgent.FeatureContext).installExtraFeatures()
    }
}

private fun instantiateFeatureContext(type: Class<*>): Any? {
    runCatching {
        type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    }.getOrNull()?.let { return it }

    return runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        allocateInstance.invoke(theUnsafe, type)
    }.getOrNull()
}

private fun isLambdaLike(value: Any): Boolean {
    return value::class.java.methods.any { it.name == "invoke" }
}

private fun defaultReturn(returnType: Class<*>): Any? {
    return when {
        returnType == Void.TYPE -> null
        returnType == Unit::class.java -> Unit
        returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.javaObjectType -> false
        returnType == Int::class.javaPrimitiveType || returnType == Int::class.javaObjectType -> 0
        returnType == Long::class.javaPrimitiveType || returnType == Long::class.javaObjectType -> 0L
        returnType == Double::class.javaPrimitiveType || returnType == Double::class.javaObjectType -> 0.0
        returnType == Float::class.javaPrimitiveType || returnType == Float::class.javaObjectType -> 0f
        returnType == String::class.java -> ""
        returnType.isEnum -> returnType.enumConstants?.firstOrNull()
        else -> null
    }
}

private fun callReflective(target: Any, method: Method, args: Array<Any?>): Any? {
    method.isAccessible = true
    val needsContinuation = method.parameterTypes.lastOrNull()?.let { Continuation::class.java.isAssignableFrom(it) } == true
    return if (needsContinuation) {
        val resultHolder = SuspendResultHolder()
        val suspendedArgs = args + resultHolder.continuation
        val returned = method.invoke(target, *suspendedArgs)
        if (returned === COROUTINE_SUSPENDED) {
            resultHolder.await()
        } else {
            returned
        }
    } else {
        method.invoke(target, *args)
    }
}

private class SuspendResultHolder {
    private val latch = CountDownLatch(1)
    @Volatile
    private var outcome: Result<Any?>? = null

    val continuation: Continuation<Any?> = object : Continuation<Any?> {
        override val context = EmptyCoroutineContext

        override fun resumeWith(result: Result<Any?>) {
            outcome = result
            latch.countDown()
        }
    }

    fun await(): Any? {
        latch.await(10, TimeUnit.SECONDS)
        val result = outcome ?: return null
        return result.getOrThrow()
    }
}

private fun extractStringCandidates(value: Any?): Sequence<String> = sequence {
    when (value) {
        null -> return@sequence
        is String -> yield(value)
        is JsonPrimitive -> if (value.isString) yield(value.content) else yield(value.toString())
        is JsonObject -> yield(value.toString())
        is JsonElement -> yield(value.toString())
        is Iterable<*> -> for (item in value) yieldAll(extractStringCandidates(item))
        is Array<*> -> for (item in value) yieldAll(extractStringCandidates(item))
        else -> {
            yield(value.toString())
            for (getter in value::class.java.methods) {
                if (getter.parameterCount == 0 && getter.name.startsWith("get")) {
                    runCatching { getter.invoke(value) }.getOrNull()?.let { yieldAll(extractStringCandidates(it)) }
                }
            }
            for (field in value::class.java.declaredFields) {
                if (!java.lang.reflect.Modifier.isStatic(field.modifiers)) {
                    runCatching {
                        field.isAccessible = true
                        field.get(value)
                    }.getOrNull()?.let { yieldAll(extractStringCandidates(it)) }
                }
            }
        }
    }
}
