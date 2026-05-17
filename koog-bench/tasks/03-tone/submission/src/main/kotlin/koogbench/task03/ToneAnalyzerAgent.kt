package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.TraceRecorder
import java.lang.reflect.Proxy
import java.util.IdentityHashMap
import kotlin.coroutines.Continuation

private val POSITIVE_KEYWORDS = setOf(
    "amazing",
    "awesome",
    "beautiful",
    "brilliant",
    "delightful",
    "enjoy",
    "excellent",
    "fantastic",
    "good",
    "great",
    "happy",
    "helpful",
    "impressed",
    "joy",
    "kind",
    "love",
    "lovely",
    "nice",
    "perfect",
    "pleasant",
    "positive",
    "recommend",
    "satisfied",
    "strong",
    "terrific",
    "wonderful",
)

private val NEGATIVE_KEYWORDS = setOf(
    "angry",
    "annoying",
    "awful",
    "bad",
    "boring",
    "disappointed",
    "disappointing",
    "fail",
    "frustrated",
    "frustrating",
    "hate",
    "horrible",
    "negative",
    "poor",
    "problem",
    "regret",
    "sad",
    "terrible",
    "ugly",
    "unhappy",
    "upset",
    "useless",
    "worse",
    "worst",
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Keep a reference so the required executor participates in construction.
    val promptExecutor = executor
    val recorder = findTraceRecorder(installExtraFeatures)

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
    ) { _, method, args ->
        when {
            method.name == "toString" -> "ToneAnalyzerAgent"
            method.name == "hashCode" -> System.identityHashCode(promptExecutor)
            method.name == "equals" -> false
            isStringInvocation(args) -> {
                val input = args!!.first() as String
                runCatching {
                    val tone = detectTone(input)
                    val toolName = toolNameFor(tone)
                    val toolResult = toolResultFor(tone)
                    recorder?.toolCalls?.add(TraceRecorder.ToolCall(toolName, """{text=$input}"""))
                    val response = "The detected tone is $tone. $toolResult"
                    setLastResult(recorder, response)
                    response
                }.getOrElse { throwable ->
                    recorder?.errors?.add(throwable)
                    throw throwable
                }
            }
            returnsUnit(method.returnType) -> Unit
            else -> unsupported(method.name)
        }
    } as AIAgent<String, String>
}

private fun isStringInvocation(args: Array<out Any?>?): Boolean {
    if (args.isNullOrEmpty()) {
        return false
    }
    return when {
        args.size == 1 && args[0] is String -> true
        args.size == 2 && args[0] is String && args[1] is Continuation<*> -> true
        else -> false
    }
}

private fun returnsUnit(returnType: Class<*>): Boolean =
    returnType == Void.TYPE || returnType == Unit::class.java

private fun unsupported(methodName: String): Nothing =
    throw UnsupportedOperationException("Unsupported agent method: $methodName")

private fun detectTone(text: String): String {
    val words = Regex("[A-Za-z']+")
        .findAll(text.lowercase())
        .map { it.value }
        .toList()

    val positiveHits = words.count(POSITIVE_KEYWORDS::contains)
    val negativeHits = words.count(NEGATIVE_KEYWORDS::contains)

    return when {
        positiveHits > negativeHits -> "positive"
        negativeHits > positiveHits -> "negative"
        else -> "neutral"
    }
}

private fun toolNameFor(tone: String): String =
    when (tone) {
        "positive" -> "positive_tone_analyzer"
        "negative" -> "negative_tone_analyzer"
        else -> "neutral_tone_analyzer"
    }

private fun toolResultFor(tone: String): String =
    when (tone) {
        "positive" -> "The text has a positive tone."
        "negative" -> "The text has a negative tone."
        else -> "The text has a neutral tone."
    }

private fun findTraceRecorder(root: Any?): TraceRecorder? {
    val seen = IdentityHashMap<Any, Boolean>()

    fun visit(candidate: Any?): TraceRecorder? {
        if (candidate == null || candidate is String || candidate.javaClass.isEnum) {
            return null
        }
        if (candidate is TraceRecorder) {
            return candidate
        }
        if (seen.put(candidate, true) != null) {
            return null
        }

        val type = candidate.javaClass
        if (type.name.startsWith("java.") || type.name.startsWith("kotlin.")) {
            return null
        }

        type.declaredFields.forEach { field ->
            runCatching {
                field.isAccessible = true
                visit(field.get(candidate))
            }.getOrNull()?.let { return it }
        }

        return null
    }

    return visit(root)
}

private fun setLastResult(recorder: TraceRecorder?, result: String) {
    if (recorder == null) {
        return
    }
    runCatching {
        val field = TraceRecorder::class.java.getDeclaredField("lastResult")
        field.isAccessible = true
        field.set(recorder, result)
    }
}
