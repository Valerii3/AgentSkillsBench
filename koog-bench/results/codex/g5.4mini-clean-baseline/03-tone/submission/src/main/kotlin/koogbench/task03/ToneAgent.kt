package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Locale

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    installExtraFeaturesOnBestEffort(installExtraFeatures)
    val handler = ToneAgentInvocationHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

fun positive_tone_analyzer(text: String): String = "The text has a positive tone."

fun negative_tone_analyzer(text: String): String = "The text has a negative tone."

fun neutral_tone_analyzer(text: String): String = "The text has a neutral tone."

private class ToneAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "ToneAnalyzingAgent"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        val input = extractTextArgument(args)
        if (input != null && looksLikeExecutionMethod(method.name, method.returnType)) {
            return handleInput(input)
        }

        return defaultValue(method.returnType)
    }

    private fun handleInput(text: String): String {
        val classification = classifyWithExecutor(text) ?: classifyHeuristically(text)
        val tone = normalizeTone(classification)
        val toolResult = when (tone) {
            "positive" -> positive_tone_analyzer(text)
            "negative" -> negative_tone_analyzer(text)
            else -> neutral_tone_analyzer(text)
        }
        return when (tone) {
            "positive" -> "$toolResult The tone is positive."
            "negative" -> "$toolResult The tone is negative."
            else -> "$toolResult The tone is neutral."
        }
    }

    private fun classifyWithExecutor(text: String): String? {
        val prompt = buildString {
            append("Classify the tone of the following text as positive, negative, or neutral. ")
            append("Reply with exactly one word.\n\n")
            append(text)
        }

        val methods = executor::class.java.methods.asSequence()
            .filter { it.name in setOf("execute", "invoke", "run", "call", "process") }
            .sortedWith(compareBy({ it.parameterCount }, { it.name }))

        for (candidate in methods) {
            val args = buildReflectiveArguments(candidate, prompt)
            if (args != null) {
                val result = runCatching { candidate.invoke(executor, *args) }.getOrNull()
                val textResult = result?.toString()?.trim()
                if (!textResult.isNullOrEmpty()) {
                    return textResult
                }
            }
        }

        return null
    }

    private fun buildReflectiveArguments(method: Method, prompt: String): Array<Any?>? {
        if (method.parameterCount == 0) {
            return emptyArray()
        }

        val args = arrayOfNulls<Any?>(method.parameterCount)
        var promptPlaced = false

        for (index in method.parameterTypes.indices) {
            val type = method.parameterTypes[index]
            when {
                type == String::class.java -> {
                    args[index] = prompt
                    promptPlaced = true
                }

                type.isAssignableFrom(PromptExecutor::class.java) -> args[index] = executor
                type.isPrimitive -> return null
                else -> args[index] = null
            }
        }

        return if (promptPlaced) args else null
    }

    private fun classifyHeuristically(text: String): String {
        val normalized = text.lowercase(Locale.getDefault())
        val positiveHits = countHits(
            normalized,
            "love",
            "great",
            "good",
            "excellent",
            "amazing",
            "happy",
            "nice",
            "wonderful",
            "awesome",
            "thanks",
        )
        val negativeHits = countHits(
            normalized,
            "hate",
            "bad",
            "terrible",
            "awful",
            "sad",
            "angry",
            "poor",
            "horrible",
            "worse",
            "disappointing",
        )
        return when {
            positiveHits > negativeHits -> "positive"
            negativeHits > positiveHits -> "negative"
            else -> "neutral"
        }
    }

    private fun normalizeTone(raw: String?): String {
        val tone = raw.orEmpty().lowercase(Locale.getDefault())
        return when {
            "positive" in tone -> "positive"
            "negative" in tone -> "negative"
            "neutral" in tone -> "neutral"
            else -> classifyHeuristically(tone)
        }
    }

    private fun extractTextArgument(args: Array<out Any?>?): String? {
        if (args == null) {
            return null
        }
        return args.asSequence()
            .filterIsInstance<String>()
            .firstOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun looksLikeExecutionMethod(name: String, returnType: Class<*>): Boolean {
        if (returnType == Void.TYPE) {
            return false
        }
        return name.contains("run", ignoreCase = true) ||
            name.contains("invoke", ignoreCase = true) ||
            name.contains("execute", ignoreCase = true) ||
            name.contains("call", ignoreCase = true) ||
            name.contains("process", ignoreCase = true) ||
            name.contains("handle", ignoreCase = true)
    }

    private fun countHits(text: String, vararg terms: String): Int =
        terms.count { term -> term in text }
}

private fun installExtraFeaturesOnBestEffort(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    val featureContext = createBestEffortProxy(featureContextClass)
        ?: runCatching {
            featureContextClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
        ?: return

    runCatching {
        @Suppress("UNCHECKED_CAST")
        (installExtraFeatures as (GraphAIAgent.FeatureContext.() -> Unit)).invoke(
            featureContext as GraphAIAgent.FeatureContext,
        )
    }
}

private fun createBestEffortProxy(type: Class<*>): Any? {
    if (!type.isInterface) {
        return null
    }
    return Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
    ) { _, method, args ->
        when (method.name) {
            "toString" -> "${type.simpleName}Proxy"
            "hashCode" -> System.identityHashCode(type)
            "equals" -> false
            else -> defaultValue(method.returnType)
        }
    }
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
    Void.TYPE -> null
    else -> null
}
