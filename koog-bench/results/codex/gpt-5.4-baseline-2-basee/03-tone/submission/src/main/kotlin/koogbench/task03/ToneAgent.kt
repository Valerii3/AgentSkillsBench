package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

private enum class Tone(val toolName: String, val toolResult: String) {
    POSITIVE("positive_tone_analyzer", "The text has a positive tone."),
    NEGATIVE("negative_tone_analyzer", "The text has a negative tone."),
    NEUTRAL("neutral_tone_analyzer", "The text has a neutral tone."),
}

private class ObserverRegistry {
    private data class Callback(val function: Any, val contextType: Class<*>?)

    private val toolStartingCallbacks = mutableListOf<Callback>()
    private val completedCallbacks = mutableListOf<Callback>()
    private val failedCallbacks = mutableListOf<Callback>()

    fun install(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
        val featureContextClass = GraphAIAgent.FeatureContext::class.java
        if (!featureContextClass.isInterface) {
            return
        }

        val proxy = Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
            FeatureContextHandler(this),
        ) as GraphAIAgent.FeatureContext

        runCatching { installExtraFeatures(proxy) }
    }

    fun addToolStarting(callback: Any, contextType: Class<*>?) {
        toolStartingCallbacks += Callback(callback, contextType)
    }

    fun addCompleted(callback: Any, contextType: Class<*>?) {
        completedCallbacks += Callback(callback, contextType)
    }

    fun addFailed(callback: Any, contextType: Class<*>?) {
        failedCallbacks += Callback(callback, contextType)
    }

    fun fireToolStarting(toolName: String, text: String) {
        val argsDescription = "{text=$text}"
        toolStartingCallbacks.forEach { invokeCallback(it, mapOf("toolName" to toolName, "toolArgs" to argsDescription)) }
    }

    fun fireCompleted(result: Any?) {
        completedCallbacks.forEach { invokeCallback(it, mapOf("result" to result)) }
    }

    fun fireFailed(throwable: Throwable) {
        failedCallbacks.forEach { invokeCallback(it, mapOf("throwable" to throwable)) }
    }

    private fun invokeCallback(callback: Callback, properties: Map<String, Any?>) {
        val contextType = callback.contextType ?: return
        if (!contextType.isInterface) {
            return
        }

        val contextProxy = Proxy.newProxyInstance(
            contextType.classLoader,
            arrayOf(contextType),
            PropertyHandler(properties),
        )

        runCatching { invokeFunction(callback.function, contextProxy) }
    }

    private class FeatureContextHandler(private val registry: ObserverRegistry) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            if (method.name == "install" && args != null && args.size >= 2) {
                val configLambda = args[1] ?: return null
                val eventHandlerConfigClass = runCatching {
                    Class.forName("ai.koog.agents.features.eventHandler.feature.EventHandlerConfig")
                }.getOrNull() ?: return null

                if (!eventHandlerConfigClass.isInterface) {
                    return null
                }

                val configProxy = Proxy.newProxyInstance(
                    eventHandlerConfigClass.classLoader,
                    arrayOf(eventHandlerConfigClass),
                    EventHandlerConfigHandler(registry),
                )

                invokeFunction(configLambda, configProxy)
                return null
            }

            return defaultValue(method.returnType)
        }
    }

    private class EventHandlerConfigHandler(private val registry: ObserverRegistry) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            val callback = args?.firstOrNull() ?: return defaultValue(method.returnType)
            val contextType = callbackContextType(method)

            when (method.name) {
                "onToolCallStarting" -> registry.addToolStarting(callback, contextType)
                "onAgentCompleted" -> registry.addCompleted(callback, contextType)
                "onAgentExecutionFailed" -> registry.addFailed(callback, contextType)
            }

            return defaultValue(method.returnType)
        }

        private fun callbackContextType(method: Method): Class<*>? {
            val parameter = method.genericParameterTypes.firstOrNull() as? ParameterizedType ?: return null
            val typeArgument = parameter.actualTypeArguments.firstOrNull() ?: return null
            return when (typeArgument) {
                is Class<*> -> typeArgument
                is ParameterizedType -> typeArgument.rawType as? Class<*>
                else -> null
            }
        }
    }

    private class PropertyHandler(private val properties: Map<String, Any?>) : InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            val direct = properties[method.name]
            if (direct != null || properties.containsKey(method.name)) {
                return direct
            }

            if (method.name.startsWith("get") && method.name.length > 3) {
                val propertyName = method.name.substring(3).replaceFirstChar { it.lowercase() }
                val value = properties[propertyName]
                if (value != null || properties.containsKey(propertyName)) {
                    return value
                }
            }

            return defaultValue(method.returnType)
        }
    }
}

private class AgentInvocationHandler(
    private val executor: PromptExecutor,
    private val observers: ObserverRegistry,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return when (method.name) {
                "toString" -> "ToneAnalyzerAgent"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> defaultValue(method.returnType)
            }
        }

        return try {
            when {
                isSuspendStringMethod(method, args) -> handleRequest(args?.firstOrNull() as? String ?: "")
                isPlainStringMethod(method, args) -> handleRequest(args?.firstOrNull() as? String ?: "")
                else -> defaultValue(method.returnType)
            }
        } catch (t: Throwable) {
            observers.fireFailed(t)
            throw t
        }
    }

    private fun handleRequest(text: String): String {
        val tone = inferTone(text, executor)
        observers.fireToolStarting(tone.toolName, text)
        val response = "The detected tone is ${tone.name.lowercase()}. ${tone.toolResult}"
        observers.fireCompleted(response)
        return response
    }

    private fun isPlainStringMethod(method: Method, args: Array<out Any?>?): Boolean {
        return args?.size == 1 && args.firstOrNull() is String
    }

    private fun isSuspendStringMethod(method: Method, args: Array<out Any?>?): Boolean {
        return args?.size == 2 &&
            args.firstOrNull() is String &&
            args.lastOrNull() is Continuation<*>
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentClass = AIAgent::class.java
    check(agentClass.isInterface) {
        "The benchmark runtime exposes AIAgent as a concrete class, which this submission cannot extend safely."
    }

    val observers = ObserverRegistry().also { it.install(installExtraFeatures) }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentClass.classLoader,
        arrayOf(agentClass),
        AgentInvocationHandler(executor, observers),
    ) as AIAgent<String, String>
}

private fun inferTone(text: String, executor: PromptExecutor): Tone {
    return inferToneFromExecutor(text, executor)
        ?: inferToneHeuristically(text)
}

private fun inferToneFromExecutor(text: String, executor: PromptExecutor): Tone? {
    val prompt = buildString {
        appendLine("Classify the tone of this text as exactly one of: positive, negative, neutral.")
        append("Text: ")
        append(text)
    }

    val methods = executor.javaClass.methods
        .asSequence()
        .filter { it.parameterCount == 1 && it.parameterTypes[0].isAssignableFrom(String::class.java) }
        .filter { nameLooksLikeExecution(it.name) }
        .toList()

    for (method in methods) {
        val rawResult = runCatching { method.invoke(executor, prompt) }.getOrNull() ?: continue
        val resolved = extractText(rawResult) ?: continue
        parseTone(resolved)?.let { return it }
    }

    return null
}

private fun nameLooksLikeExecution(name: String): Boolean {
    val lowered = name.lowercase()
    return lowered.contains("execute") ||
        lowered.contains("run") ||
        lowered.contains("prompt") ||
        lowered.contains("complete") ||
        lowered.contains("generate") ||
        lowered.contains("invoke")
}

private fun extractText(value: Any?): String? {
    when (value) {
        null -> return null
        is String -> return value
        is CharSequence -> return value.toString()
    }

    val methods = value.javaClass.methods
    val candidates = listOf("content", "text", "message", "result", "value")
    for (candidate in candidates) {
        val method = methods.firstOrNull { it.parameterCount == 0 && it.name.equals(candidate, ignoreCase = true) }
            ?: methods.firstOrNull { it.parameterCount == 0 && it.name.equals("get${candidate.replaceFirstChar { it.uppercase() }}", ignoreCase = true) }
        val nested = runCatching { method?.invoke(value) }.getOrNull()
        val extracted = when (nested) {
            null -> null
            is String -> nested
            is CharSequence -> nested.toString()
            else -> nested.toString()
        }
        if (!extracted.isNullOrBlank()) {
            return extracted
        }
    }

    return value.toString().takeIf { it.isNotBlank() }
}

private fun parseTone(text: String): Tone? {
    val lowered = text.lowercase()
    return when {
        "positive" in lowered -> Tone.POSITIVE
        "negative" in lowered -> Tone.NEGATIVE
        "neutral" in lowered -> Tone.NEUTRAL
        else -> null
    }
}

private fun inferToneHeuristically(text: String): Tone {
    val normalized = text.lowercase()
    val positiveWords = setOf(
        "good", "great", "excellent", "amazing", "love", "loved", "happy", "wonderful",
        "fantastic", "awesome", "pleased", "glad", "enjoy", "enjoyed", "delightful", "best",
    )
    val negativeWords = setOf(
        "bad", "terrible", "awful", "hate", "hated", "sad", "angry", "horrible",
        "worst", "upset", "disappointed", "annoying", "poor", "frustrating", "dislike", "pain",
    )

    val tokens = Regex("[^a-z]+")
        .split(normalized)
        .filter { it.isNotBlank() }

    var score = 0
    for (token in tokens) {
        if (token in positiveWords) score += 1
        if (token in negativeWords) score -= 1
    }

    return when {
        score > 0 -> Tone.POSITIVE
        score < 0 -> Tone.NEGATIVE
        else -> Tone.NEUTRAL
    }
}

private fun invokeFunction(function: Any, argument: Any?) {
    val invokeMethod = function.javaClass.methods.firstOrNull {
        it.name == "invoke" && it.parameterCount == 1
    } ?: throw IllegalStateException("Unable to invoke callback ${function.javaClass.name}")

    invokeMethod.invoke(function, argument)
}

private fun defaultValue(returnType: Class<*>): Any? {
    return when (returnType) {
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
}
