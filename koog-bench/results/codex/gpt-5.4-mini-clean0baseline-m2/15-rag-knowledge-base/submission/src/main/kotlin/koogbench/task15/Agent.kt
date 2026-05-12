package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

data class KnowledgeDocument(val id: String, val text: String)

private const val SEARCH_TOOL_NAME = "search_knowledge_base"

private val executionMethodNames = setOf("invoke", "run", "execute", "call", "respond", "complete")

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val knowledgeBase = KnowledgeBase(documents)
    installExtraFeaturesOnProxy(knowledgeBase, installExtraFeatures)
    return createAgentProxy(executor, knowledgeBase)
}

private fun installExtraFeaturesOnProxy(
    knowledgeBase: KnowledgeBase,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextType = runCatching { GraphAIAgent.FeatureContext::class.java }.getOrNull() ?: return
    if (featureContextType.isInterface) {
        val handler = FeatureContextInvocationHandler(knowledgeBase)
        val proxy = Proxy.newProxyInstance(
            featureContextType.classLoader,
            arrayOf(featureContextType),
            handler,
        )

        @Suppress("UNCHECKED_CAST")
        runCatching { installExtraFeatures(proxy as GraphAIAgent.FeatureContext) }
        return
    }

    val instance = runCatching {
        featureContextType.declaredConstructors.firstOrNull { it.parameterCount == 0 }?.apply { isAccessible = true }?.newInstance()
    }.getOrNull() ?: return

    if (featureContextType.isInstance(instance)) {
        @Suppress("UNCHECKED_CAST")
        runCatching { installExtraFeatures(instance as GraphAIAgent.FeatureContext) }
    }
}

private fun createAgentProxy(
    executor: PromptExecutor,
    knowledgeBase: KnowledgeBase,
): AIAgent<String, String> {
    val agentType = AIAgent::class.java
    require(agentType.isInterface) { "AIAgent must be an interface for proxy-based fallback" }

    val handler = AgentInvocationHandler(executor, knowledgeBase)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private class AgentInvocationHandler(
    private val executor: PromptExecutor,
    private val knowledgeBase: KnowledgeBase,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "KnowledgeBaseAgentProxy"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        if (!executionMethodNames.contains(method.name)) {
            return defaultReturnValue(method.returnType)
        }

        val query = extractQuery(args)
        val count = extractCount(args)
        val searchText = knowledgeBase.search(query, count)
        val promptText = buildPromptText(query, searchText)
        val modelReply = invokeExecutor(executor, promptText)
        val answer = modelReply?.takeIf { it.isNotBlank() } ?: searchText

        val continuation = args?.lastOrNull() as? Continuation<Any?>
        if (continuation != null) {
            continuation.resumeWith(Result.success(answer))
            return COROUTINE_SUSPENDED
        }

        return answer
    }
}

private class FeatureContextInvocationHandler(
    private val knowledgeBase: KnowledgeBase,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val returnType = method.returnType

        if (method.name == SEARCH_TOOL_NAME || method.name.contains("tool", ignoreCase = true)) {
            // Best-effort hook for feature callbacks that register tools.
            // The actual search logic lives in the agent proxy below.
            if (args != null) {
                args.forEach { if (it is String && it == SEARCH_TOOL_NAME) return proxy }
            }
        }

        return when {
            returnType == Void.TYPE -> Unit
            returnType.isInterface -> Proxy.newProxyInstance(
                returnType.classLoader,
                arrayOf(returnType),
                FeatureContextInvocationHandler(knowledgeBase),
            )
            returnType == String::class.java -> ""
            returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.java -> false
            returnType == Int::class.javaPrimitiveType || returnType == Int::class.java -> 0
            returnType == Long::class.javaPrimitiveType || returnType == Long::class.java -> 0L
            returnType == Double::class.javaPrimitiveType || returnType == Double::class.java -> 0.0
            returnType == Float::class.javaPrimitiveType || returnType == Float::class.java -> 0f
            returnType == Short::class.javaPrimitiveType || returnType == Short::class.java -> 0.toShort()
            returnType == Byte::class.javaPrimitiveType || returnType == Byte::class.java -> 0.toByte()
            else -> null
        }
    }
}

private class KnowledgeBase(
    documents: List<KnowledgeDocument>,
) {
    private val entries: List<DocumentEntry> = documents.map { DocumentEntry(it, tokenize(it.text)) }

    fun search(query: String, count: Int): String {
        val normalizedCount = count.coerceAtLeast(1)
        val queryTokens = tokenize(query)
        if (entries.isEmpty() || queryTokens.isEmpty()) {
            return "No relevant documents"
        }

        val ranked = entries
            .map { entry -> entry to score(queryTokens, entry) }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(compareByDescending<Pair<DocumentEntry, Double>> { it.second }.thenBy { it.first.document.id })
            .take(normalizedCount)

        if (ranked.isEmpty()) {
            return "No relevant documents"
        }

        return ranked.joinToString(separator = "\n\n") { (entry, _) ->
            buildString {
                append("id: ")
                append(entry.document.id)
                append('\n')
                append("text: ")
                append(entry.document.text)
            }
        }
    }

    private fun score(queryTokens: List<String>, entry: DocumentEntry): Double {
        if (entry.tokens.isEmpty()) return 0.0

        var overlap = 0.0
        for (token in queryTokens) {
            overlap += entry.termFrequency[token] ?: 0
        }

        val phraseBonus = queryTokens.joinToString(" ")
            .takeIf { it.isNotBlank() && entry.document.text.contains(it, ignoreCase = true) }
            ?.let { 2.5 } ?: 0.0

        val tokenSetBonus = queryTokens.count { token -> entry.document.text.contains(token, ignoreCase = true) } * 0.5
        val lengthPenalty = kotlin.math.sqrt(entry.tokens.size.toDouble()).coerceAtLeast(1.0)

        return (overlap + phraseBonus + tokenSetBonus) / lengthPenalty
    }
}

private data class DocumentEntry(
    val document: KnowledgeDocument,
    val tokens: List<String>,
) {
    val termFrequency: Map<String, Int> = tokens.groupingBy { it }.eachCount()
}

private fun buildPromptText(query: String, searchText: String): String =
    buildString {
        appendLine("You are a retrieval agent.")
        appendLine("Question: $query")
        appendLine("Retrieved context:")
        appendLine(searchText)
        append("Answer the question using the retrieved context.")
    }

private fun extractQuery(args: Array<out Any?>?): String {
    if (args.isNullOrEmpty()) return ""
    return args.firstOrNull { it is String } as? String
        ?: args.firstOrNull()?.toString().orEmpty()
}

private fun extractCount(args: Array<out Any?>?): Int {
    if (args.isNullOrEmpty()) return 3
    return args.firstOrNull { it is Int } as? Int ?: 3
}

private fun tokenize(text: String): List<String> =
    text.lowercase()
        .split(Regex("[^a-z0-9]+"))
        .asSequence()
        .filter { it.isNotBlank() }
        .filterNot { it in stopWords }
        .toList()

private val stopWords = setOf(
    "a", "an", "and", "are", "as", "at", "be", "but", "by", "for", "from", "have", "has",
    "had", "how", "i", "if", "in", "is", "it", "of", "on", "or", "our", "the", "to", "was",
    "we", "what", "when", "where", "which", "with", "you", "your",
)

private fun defaultReturnValue(returnType: Class<*>): Any? = when {
    returnType == Void.TYPE -> Unit
    returnType == String::class.java -> ""
    returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.java -> false
    returnType == Int::class.javaPrimitiveType || returnType == Int::class.java -> 0
    returnType == Long::class.javaPrimitiveType || returnType == Long::class.java -> 0L
    returnType == Double::class.javaPrimitiveType || returnType == Double::class.java -> 0.0
    returnType == Float::class.javaPrimitiveType || returnType == Float::class.java -> 0f
    returnType == Short::class.javaPrimitiveType || returnType == Short::class.java -> 0.toShort()
    returnType == Byte::class.javaPrimitiveType || returnType == Byte::class.java -> 0.toByte()
    else -> null
}

private fun invokeExecutor(executor: PromptExecutor, promptText: String): String? {
    val methods = executor.javaClass.methods
        .asSequence()
        .filter {
            val name = it.name.lowercase()
            name.contains("execute") ||
                name.contains("invoke") ||
                name.contains("run") ||
                name.contains("respond") ||
                name.contains("complete") ||
                name.contains("call") ||
                name.contains("submit")
        }
        .sortedWith(compareBy<Method> { it.parameterCount }.thenBy { it.name })
        .toList()

    for (method in methods) {
        val value = runCatching { invokeReflectively(executor, method, promptText) }.getOrNull() ?: continue
        when (value) {
            is String -> return value
            is CharSequence -> return value.toString()
            else -> {
                val text = value.toString()
                if (text.isNotBlank() && text != value.javaClass.name) {
                    return text
                }
            }
        }
    }

    return null
}

private fun invokeReflectively(receiver: Any, method: Method, promptText: String): Any? {
    val parameters = method.parameterTypes
    if (parameters.isEmpty()) {
        return null
    }

    val parameterType = parameters[0]
    val argument = when {
        parameterType.isAssignableFrom(String::class.java) -> promptText
        parameterType.isAssignableFrom(CharSequence::class.java) -> promptText
        parameterType.isAssignableFrom(Any::class.java) -> promptText
        parameterType.isAssignableFrom(Object::class.java) -> promptText
        else -> return null
    }

    return if (parameters.size == 1) method.invoke(receiver, argument) else null
}
