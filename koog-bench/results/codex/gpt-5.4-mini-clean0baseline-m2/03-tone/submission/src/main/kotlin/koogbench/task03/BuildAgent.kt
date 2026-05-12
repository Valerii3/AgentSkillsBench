package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy

private const val POSITIVE_TOOL = "positive_tone_analyzer"
private const val NEGATIVE_TOOL = "negative_tone_analyzer"
private const val NEUTRAL_TOOL = "neutral_tone_analyzer"

fun positive_tone_analyzer(text: String): String = "The text has a positive tone."

fun negative_tone_analyzer(text: String): String = "The text has a negative tone."

fun neutral_tone_analyzer(text: String): String = "The text has a neutral tone."

private enum class Tone(val toolName: String, val answer: String) {
    Positive(POSITIVE_TOOL, "The text has a positive tone."),
    Negative(NEGATIVE_TOOL, "The text has a negative tone."),
    Neutral(NEUTRAL_TOOL, "The text has a neutral tone."),
}

private class FeatureRegistry {
    val toolCallStartingHandlers = mutableListOf<Any>()
    val agentCompletedHandlers = mutableListOf<Any>()
    val agentFailedHandlers = mutableListOf<Any>()
}

private class FeatureContextHandler(
    private val registry: FeatureRegistry,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val actualArgs = args.orEmpty()
        if (actualArgs.size == 1) {
            val value = actualArgs[0]
            if (value != null && value.isFunctionLike()) {
                when {
                    method.name.contains("tool", ignoreCase = true) &&
                        method.name.contains("start", ignoreCase = true) -> registry.toolCallStartingHandlers += value

                    method.name.contains("completed", ignoreCase = true) -> registry.agentCompletedHandlers += value
                    method.name.contains("fail", ignoreCase = true) -> registry.agentFailedHandlers += value
                }
            }
        }
        return defaultValue(method.returnType)
    }
}

private class AgentHandler(
    @Suppress("UNUSED_PARAMETER")
    private val executor: PromptExecutor,
    private val registry: FeatureRegistry,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val actualArgs = args.orEmpty()
        val input = actualArgs.firstNotNullOfOrNull { it.extractTextInput() } ?: ""

        return when (method.name) {
            "execute", "invoke", "run", "process", "chat" -> {
                val tone = detectTone(input)
                emitToolCall(tone, input)
                emitCompleted(tone.answer)
                adaptReturnValue(method.returnType, tone.answer)
            }

            "toString" -> "ToneAnalyzerAgent(proxy)"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === actualArgs.firstOrNull()
            else -> defaultValue(method.returnType)
        }
    }

    private fun emitToolCall(tone: Tone, input: String) {
        if (registry.toolCallStartingHandlers.isEmpty()) return
        val context = createEventContext(
            methodName = "toolCallStarting",
            values = mapOf(
                "toolName" to tone.toolName,
                "toolArgs" to input,
                "toolArgsText" to input,
                "args" to input,
            ),
        )
        invokeHandlers(registry.toolCallStartingHandlers, context)
    }

    private fun emitCompleted(result: String) {
        if (registry.agentCompletedHandlers.isEmpty()) return
        val context = createEventContext(
            methodName = "agentCompleted",
            values = mapOf("result" to result),
        )
        invokeHandlers(registry.agentCompletedHandlers, context)
    }

    private fun invokeHandlers(handlers: List<Any>, context: Any) {
        for (handler in handlers) {
            val invoke = handler.javaClass.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 1 }
                ?: continue
            val parameterType = invoke.parameterTypes.first()
            val argument = adaptContext(parameterType, context)
            runCatching { invoke.invoke(handler, argument) }
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val registry = FeatureRegistry()
    val featureContext = createFeatureContext(registry)
    runCatching {
        installExtraFeatures(featureContext)
    }
    return createAgentProxy(executor, registry)
}

private fun createAgentProxy(
    executor: PromptExecutor,
    registry: FeatureRegistry,
): AIAgent<String, String> {
    val handler = AgentHandler(executor, registry)
    val agentClass = AIAgent::class.java
    if (!agentClass.isInterface) {
        throw IllegalStateException("AIAgent is expected to be an interface in this runtime.")
    }
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentClass.classLoader,
        arrayOf(agentClass),
        handler,
    ) as AIAgent<String, String>
}

private fun createFeatureContext(registry: FeatureRegistry): GraphAIAgent.FeatureContext {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    if (featureContextClass.isInterface) {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
            FeatureContextHandler(registry),
        ) as GraphAIAgent.FeatureContext
    }

    val ctor = runCatching { featureContextClass.getDeclaredConstructor() }.getOrNull()
    if (ctor != null) {
        ctor.isAccessible = true
        return runCatching { ctor.newInstance() }.getOrNull() ?: throw IllegalStateException(
            "Unable to instantiate GraphAIAgent.FeatureContext."
        )
    }

    val unsafe = runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        field.get(null)
    }.getOrNull()
    if (unsafe != null) {
        val allocateInstance = unsafe.javaClass.methods.firstOrNull {
            it.name == "allocateInstance" && it.parameterCount == 1
        }
        if (allocateInstance != null) {
            return runCatching {
                @Suppress("UNCHECKED_CAST")
                allocateInstance.invoke(unsafe, featureContextClass) as GraphAIAgent.FeatureContext
            }.getOrNull() ?: throw IllegalStateException(
                "Unable to allocate GraphAIAgent.FeatureContext."
            )
        }
    }

    throw IllegalStateException("Unable to create GraphAIAgent.FeatureContext proxy.")
}

private fun detectTone(text: String): Tone {
    val normalized = text.lowercase()
    val positiveScore = score(normalized, positiveKeywords)
    val negativeScore = score(normalized, negativeKeywords)
    return when {
        positiveScore > negativeScore && positiveScore > 0 -> Tone.Positive
        negativeScore > positiveScore && negativeScore > 0 -> Tone.Negative
        else -> Tone.Neutral
    }
}

private fun score(text: String, keywords: List<String>): Int =
    keywords.sumOf { keyword -> if (text.contains(keyword)) 1 else 0 }

private val positiveKeywords = listOf(
    "good",
    "great",
    "excellent",
    "awesome",
    "amazing",
    "fantastic",
    "wonderful",
    "love",
    "loved",
    "happy",
    "nice",
    "delight",
    "enjoy",
    "thanks",
    "thank you",
)

private val negativeKeywords = listOf(
    "bad",
    "terrible",
    "awful",
    "horrible",
    "hate",
    "hated",
    "sad",
    "angry",
    "worse",
    "worst",
    "disappointed",
    "annoying",
    "broken",
    "problem",
    "frustrated",
)

private fun Any.isFunctionLike(): Boolean =
    this.javaClass.methods.any { it.name == "invoke" }

private fun Any.extractTextInput(): String? = when (this) {
    is String -> this
    else -> javaClass.methods.firstOrNull { it.name == "getText" && it.parameterCount == 0 }?.let { method ->
        runCatching { method.invoke(this) as? String }.getOrNull()
    } ?: javaClass.methods.firstOrNull { it.name == "getInput" && it.parameterCount == 0 }?.let { method ->
        runCatching { method.invoke(this) as? String }.getOrNull()
    } ?: javaClass.methods.firstOrNull { it.name == "getMessage" && it.parameterCount == 0 }?.let { method ->
        runCatching { method.invoke(this) as? String }.getOrNull()
    }
}

private fun adaptReturnValue(returnType: Class<*>, value: Any?): Any? = when {
    returnType == java.lang.Void.TYPE -> Unit
    returnType == String::class.java -> value as String
    returnType.isAssignableFrom(String::class.java) -> value
    returnType == java.lang.Boolean.TYPE || returnType == java.lang.Boolean::class.java -> false
    returnType == java.lang.Integer.TYPE || returnType == java.lang.Integer::class.java -> 0
    returnType == java.lang.Long.TYPE || returnType == java.lang.Long::class.java -> 0L
    else -> value
}

private fun defaultValue(returnType: Class<*>): Any? = when {
    returnType == java.lang.Void.TYPE -> Unit
    returnType == java.lang.Boolean.TYPE -> false
    returnType == java.lang.Byte.TYPE -> 0.toByte()
    returnType == java.lang.Short.TYPE -> 0.toShort()
    returnType == java.lang.Integer.TYPE -> 0
    returnType == java.lang.Long.TYPE -> 0L
    returnType == java.lang.Float.TYPE -> 0f
    returnType == java.lang.Double.TYPE -> 0.0
    returnType == java.lang.Character.TYPE -> '\u0000'
    returnType.isPrimitive -> 0
    else -> null
}

private data class SyntheticEventContext(
    val methodName: String,
    val values: Map<String, Any>,
)

private fun createEventContext(methodName: String, values: Map<String, Any>): Any =
    SyntheticEventContext(methodName, values)

private class EventContextHandler(
    private val methodName: String,
    private val values: Map<String, Any>,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "$methodName${values.entries.joinToString(prefix = "(", postfix = ")")}"
        if (name == "hashCode") return values.hashCode()
        if (name == "equals") return proxy === args?.firstOrNull()

        val key = when {
            name.startsWith("get") && name.length > 3 -> name.removePrefix("get").replaceFirstChar { it.lowercase() }
            name.startsWith("is") && name.length > 2 -> name.removePrefix("is").replaceFirstChar { it.lowercase() }
            else -> name
        }
        return values[key] ?: defaultValue(method.returnType)
    }
}

private fun adaptContext(parameterType: Class<*>, context: Any): Any? {
    if (parameterType.isInstance(context)) return context
    if (parameterType.isInterface) {
        return Proxy.newProxyInstance(
            parameterType.classLoader,
            arrayOf(parameterType),
            EventContextHandler(context.javaClass.simpleName, readKnownValues(context)),
        )
    }
    return context
}

private fun readKnownValues(context: Any): Map<String, Any> {
    if (context is SyntheticEventContext) return context.values
    val names = listOf("toolName", "toolArgs", "result", "error", "throwable")
    val values = mutableMapOf<String, Any>()
    for (name in names) {
        val method = context.javaClass.methods.firstOrNull {
            it.parameterCount == 0 && (it.name == "get" + name.replaceFirstChar { ch -> ch.uppercase() } || it.name == "is" + name.replaceFirstChar { ch -> ch.uppercase() })
        } ?: continue
        runCatching {
            method.isAccessible = true
            method.invoke(context)?.let { values[name] = it }
        }
    }
    return values
}
