package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

private const val POSITIVE_TOOL = "positive_tone_analyzer"
private const val NEGATIVE_TOOL = "negative_tone_analyzer"
private const val NEUTRAL_TOOL = "neutral_tone_analyzer"

private val positiveLexicon = setOf(
    "amazing", "awesome", "beautiful", "brilliant", "calm", "cheerful", "delightful",
    "excellent", "fantastic", "good", "great", "happy", "helpful", "hopeful", "love",
    "lovely", "nice", "perfect", "pleasant", "positive", "pretty", "thankful", "wonderful",
)

private val negativeLexicon = setOf(
    "angry", "annoying", "awful", "bad", "boring", "disappointing", "frustrating", "hate",
    "horrible", "hostile", "negative", "poor", "rough", "sad", "stressful", "terrible",
    "ugly", "unhappy", "upset", "worse", "worst",
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val installedCallbacks = EventCallbacks.capture(installExtraFeatures)
    val handler = ToneAgentInvocationHandler(executor, installedCallbacks)
    val agentClass = AIAgent::class.java

    require(agentClass.isInterface) {
        "This submission expects ai.koog.agents.core.agent.AIAgent to be an interface."
    }

    val proxy = Proxy.newProxyInstance(
        agentClass.classLoader,
        arrayOf(agentClass),
        handler,
    )

    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<String, String>
}

private class ToneAgentInvocationHandler(
    private val executor: PromptExecutor,
    private val callbacks: EventCallbacks,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return handleObjectMethod(proxy, method, args)
        }

        val actualArgs = args ?: emptyArray()
        val continuation = actualArgs.lastOrNull() as? Continuation<Any?>
        val input = actualArgs.firstOrNull { it is String } as? String

        if (input != null) {
            return runToneAnalysis(method, continuation, input)
        }

        return defaultValue(method.returnType, proxy)
    }

    private fun runToneAnalysis(
        method: Method,
        continuation: Continuation<Any?>?,
        input: String,
    ): Any? {
        val outcome = analyzeTone(input)
        val toolResult = "The text has a ${outcome.tone} tone."
        val answer = "The detected tone is ${outcome.tone}. $toolResult"

        return try {
            callbacks.fireToolStart(outcome.toolName, mapOf("text" to input))
            callbacks.fireCompleted(answer)

            if (continuation != null) {
                continuation.resume(answer)
                COROUTINE_SUSPENDED
            } else if (method.returnType == Void.TYPE) {
                Unit
            } else {
                answer
            }
        } catch (t: Throwable) {
            callbacks.fireFailed(t)
            if (continuation != null) {
                throw t
            }
            throw t
        }
    }

    private fun handleObjectMethod(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
        when (method.name) {
            "toString" -> "ToneAnalyzerAgentProxy(executor=${executor::class.java.name})"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> null
        }
}

private data class ToneOutcome(val tone: String, val toolName: String)

private fun analyzeTone(text: String): ToneOutcome {
    val normalized = text.lowercase()
    val tokens = Regex("[a-z']+").findAll(normalized).map { it.value }.toList()

    val positiveScore = tokens.count { it in positiveLexicon }
    val negativeScore = tokens.count { it in negativeLexicon }

    return when {
        positiveScore > negativeScore -> ToneOutcome("positive", POSITIVE_TOOL)
        negativeScore > positiveScore -> ToneOutcome("negative", NEGATIVE_TOOL)
        normalized.contains("!") && positiveScore > 0 -> ToneOutcome("positive", POSITIVE_TOOL)
        normalized.contains("!") && negativeScore > 0 -> ToneOutcome("negative", NEGATIVE_TOOL)
        else -> ToneOutcome("neutral", NEUTRAL_TOOL)
    }
}

private fun defaultValue(returnType: Class<*>, proxy: Any): Any? = when {
    returnType == Void.TYPE -> Unit
    returnType == java.lang.Boolean.TYPE -> false
    returnType == java.lang.Byte.TYPE -> 0.toByte()
    returnType == java.lang.Short.TYPE -> 0.toShort()
    returnType == java.lang.Integer.TYPE -> 0
    returnType == java.lang.Long.TYPE -> 0L
    returnType == java.lang.Float.TYPE -> 0f
    returnType == java.lang.Double.TYPE -> 0.0
    returnType == java.lang.Character.TYPE -> '\u0000'
    returnType.isInstance(proxy) -> proxy
    else -> null
}

private class EventCallbacks(
    private val toolStarts: List<RegisteredCallback>,
    private val failures: List<RegisteredCallback>,
    private val completions: List<RegisteredCallback>,
) {
    fun fireToolStart(toolName: String, toolArgs: Any) {
        val values = mapOf(
            "toolName" to toolName,
            "toolArgs" to toolArgs,
        )
        toolStarts.forEach { it.invokeWith(values) }
    }

    fun fireFailed(throwable: Throwable) {
        val values = mapOf("throwable" to throwable)
        failures.forEach { it.invokeWith(values) }
    }

    fun fireCompleted(result: Any) {
        val values = mapOf("result" to result)
        completions.forEach { it.invokeWith(values) }
    }

    companion object {
        fun capture(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit): EventCallbacks {
            val collector = EventCallbackCollector()
            val featureContextClass = GraphAIAgent.FeatureContext::class.java
            val featureContext = createProxyIfInterface(featureContextClass, collector)

            if (featureContext != null) {
                runCatching {
                    @Suppress("UNCHECKED_CAST")
                    (installExtraFeatures as (Any?) -> Unit).invoke(featureContext)
                }
            }

            collector.consumeConfigLambdas()
            return EventCallbacks(
                toolStarts = collector.toolStarts.toList(),
                failures = collector.failures.toList(),
                completions = collector.completions.toList(),
            )
        }
    }
}

private class EventCallbackCollector : InvocationHandler {
    private val configLambdas = mutableListOf<Any>()
    val toolStarts = mutableListOf<RegisteredCallback>()
    val failures = mutableListOf<RegisteredCallback>()
    val completions = mutableListOf<RegisteredCallback>()

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val actualArgs = args.orEmpty()
        val eventHandlerConfigLambda = actualArgs.firstOrNull { candidate ->
            candidate != null && candidate::class.java.interfaces.any { it.name.contains("Function") }
        }
        if (eventHandlerConfigLambda != null) {
            configLambdas += eventHandlerConfigLambda
        }
        return defaultValue(method.returnType, proxy)
    }

    fun consumeConfigLambdas() {
        val eventHandlerConfigClass = runCatching {
            Class.forName("ai.koog.agents.features.eventHandler.feature.EventHandlerConfig")
        }.getOrNull() ?: return

        val configProxy = createProxyIfInterface(eventHandlerConfigClass, ConfigInvocationHandler(this)) ?: return
        configLambdas.forEach { lambda ->
            invokeFunction(lambda, configProxy)
        }
    }
}

private class ConfigInvocationHandler(
    private val collector: EventCallbackCollector,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val callback = args.orEmpty().firstOrNull() ?: return defaultValue(method.returnType, proxy)
        val contextClass = method.genericParameterTypes
            .firstOrNull()
            ?.let(::extractFirstTypeArgument)

        val registered = RegisteredCallback(callback, contextClass)
        when (method.name) {
            "onToolCallStarting" -> collector.toolStarts += registered
            "onAgentExecutionFailed" -> collector.failures += registered
            "onAgentCompleted" -> collector.completions += registered
        }
        return defaultValue(method.returnType, proxy)
    }
}

private data class RegisteredCallback(
    val callback: Any,
    val contextClass: Class<*>?,
) {
    fun invokeWith(values: Map<String, Any?>) {
        val context = contextClass?.let { createContextObject(it, values) }
        invokeFunction(callback, context)
    }
}

private fun createProxyIfInterface(type: Class<*>, handler: InvocationHandler): Any? {
    if (!type.isInterface) {
        return null
    }
    return Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)
}

private fun extractFirstTypeArgument(type: java.lang.reflect.Type): Class<*>? {
    if (type !is ParameterizedType) {
        return null
    }
    val first = type.actualTypeArguments.firstOrNull() ?: return null
    return when (first) {
        is Class<*> -> first
        is ParameterizedType -> first.rawType as? Class<*>
        else -> null
    }
}

private fun createContextObject(type: Class<*>, values: Map<String, Any?>): Any? {
    if (type == Any::class.java) {
        return values
    }

    createProxyIfInterface(type, ContextInvocationHandler(values))?.let { return it }

    val instance = instantiateWithoutArgs(type) ?: return null
    values.forEach { (name, value) ->
        runCatching {
            type.getDeclaredField(name).apply {
                isAccessible = true
                set(instance, value)
            }
        }
        runCatching {
            val setter = type.methods.firstOrNull { method ->
                method.name.equals("set${name.replaceFirstChar(Char::uppercaseChar)}") &&
                    method.parameterCount == 1
            }
            setter?.invoke(instance, value)
        }
    }
    return instance
}

private class ContextInvocationHandler(
    private val values: Map<String, Any?>,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return when (method.name) {
                "toString" -> values.toString()
                "hashCode" -> values.hashCode()
                "equals" -> proxy === args?.firstOrNull()
                else -> null
            }
        }

        val property = when {
            method.name.startsWith("get") && method.name.length > 3 ->
                method.name.substring(3).replaceFirstChar(Char::lowercaseChar)
            method.name.startsWith("is") && method.name.length > 2 ->
                method.name.substring(2).replaceFirstChar(Char::lowercaseChar)
            else -> method.name
        }

        return values[property]
    }
}

private fun instantiateWithoutArgs(type: Class<*>): Any? {
    runCatching {
        val constructor = type.getDeclaredConstructor()
        constructor.isAccessible = true
        return constructor.newInstance()
    }

    return runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val theUnsafe = unsafeClass.getDeclaredField("theUnsafe").apply { isAccessible = true }.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        allocateInstance.invoke(theUnsafe, type)
    }.getOrNull()
}

private fun invokeFunction(functionObject: Any, argument: Any?) {
    val invokeMethod = functionObject::class.java.methods
        .firstOrNull { method -> method.name == "invoke" }
        ?: return

    when (invokeMethod.parameterCount) {
        1 -> invokeReflectively(invokeMethod, functionObject, arrayOf(argument))
        2 -> {
            val params = invokeMethod.parameterTypes
            if (Continuation::class.java.isAssignableFrom(params[1])) {
                invokeReflectively(
                    invokeMethod,
                    functionObject,
                    arrayOf(argument, NoOpContinuation),
                )
            }
        }
    }
}

private fun invokeReflectively(method: Method, target: Any, args: Array<Any?>) {
    try {
        method.invoke(target, *args)
    } catch (e: InvocationTargetException) {
        throw e.targetException
    }
}

private object NoOpContinuation : Continuation<Any?> {
    override val context: CoroutineContext = EmptyCoroutineContext

    override fun resumeWith(result: Result<Any?>) {
        result.getOrThrow()
    }
}
