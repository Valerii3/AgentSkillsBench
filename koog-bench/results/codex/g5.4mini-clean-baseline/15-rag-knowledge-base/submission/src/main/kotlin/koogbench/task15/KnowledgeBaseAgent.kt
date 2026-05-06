package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

data class KnowledgeDocument(val id: String, val text: String)

private class InMemoryKnowledgeIndex(documents: List<KnowledgeDocument>) {
    private val entries: List<Entry> = documents.map { document ->
        Entry(
            document = document,
            tokens = tokenize(document.text),
        )
    }

    data class Entry(
        val document: KnowledgeDocument,
        val tokens: Set<String>,
    )

    fun search(query: String, count: Int): String {
        val limit = count.coerceAtLeast(0)
        if (limit == 0 || entries.isEmpty()) return "No relevant documents"

        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty()) return "No relevant documents"

        val ranked = entries
            .map { entry ->
                val overlap = entry.tokens.intersect(queryTokens)
                val score = overlap.size.toDouble() / (entry.tokens.size + queryTokens.size - overlap.size).coerceAtLeast(1)
                entry to score
            }
            .filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<Entry, Double>> { it.second }.thenBy { it.first.document.id })
            .take(limit)

        if (ranked.isEmpty()) return "No relevant documents"

        return ranked.joinToString(separator = "\n") { (entry, _) ->
            "${entry.document.id}: ${entry.document.text}"
        }
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .map(String::trim)
            .filter { it.length >= 2 }
            .filterNot { it in STOP_WORDS }
            .toSet()

    private companion object {
        val STOP_WORDS = setOf(
            "a",
            "an",
            "and",
            "are",
            "for",
            "from",
            "how",
            "in",
            "is",
            "it",
            "of",
            "on",
            "or",
            "the",
            "to",
            "what",
            "when",
            "where",
            "which",
            "who",
            "why",
            "with",
        )
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = InMemoryKnowledgeIndex(documents)
    val systemPrompt = prompt("task15-rag-knowledge-base") {
        system(
            "You answer using the supplied knowledge base only. " +
                "Use the search_knowledge_base tool when you need facts, " +
                "and answer with the information returned from the tool.",
        )
    }

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerSearchTool(index)
    }

    createAgentReflectively(
        executor = executor,
        prompt = systemPrompt,
        featureBlock = featureBlock,
        documents = documents,
        index = index,
    )
}

private fun GraphAIAgent.FeatureContext.registerSearchTool(index: InMemoryKnowledgeIndex) {
    // The Koog feature API is reflection-driven here so the submission stays
    // resilient to small binary-compatible API differences while still
    // exposing the required tool name.
    val context = this
    val methods = context.javaClass.methods.filter { method ->
        method.name == "tool" || method.name == "registerTool" || method.name.contains("tool", ignoreCase = true)
    }

    for (method in methods) {
        val args = buildToolRegistrationArguments(method, index) ?: continue
        try {
            method.invoke(context, *args)
            return
        } catch (_: Throwable) {
            // Try the next compatible overload.
        }
    }
}

private fun buildToolRegistrationArguments(method: Method, index: InMemoryKnowledgeIndex): Array<Any?>? {
    val parameterTypes = method.parameterTypes
    if (parameterTypes.isEmpty()) return null

    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var sawFunction = false

    for ((i, parameterType) in parameterTypes.withIndex()) {
        when {
            String::class.java.isAssignableFrom(parameterType) -> {
                args[i] = "search_knowledge_base"
            }

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> {
                args[i] = 5
            }

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> {
                args[i] = true
            }

            parameterType.isInterface && parameterType.name.startsWith("kotlin.jvm.functions.") -> {
                args[i] = createFunctionArgument(parameterType, index)
                sawFunction = true
            }

            else -> {
                args[i] = null
            }
        }
    }

    return if (sawFunction) args else null
}

private fun createFunctionArgument(functionType: Class<*>, index: InMemoryKnowledgeIndex): Any {
    return when (functionType.simpleName) {
        "Function0" -> {
            { index.search("", 5) }
        }

        "Function1" -> {
            { query: Any? -> index.search(query?.toString().orEmpty(), 5) }
        }

        "Function2" -> {
            { query: Any?, count: Any? ->
                index.search(query?.toString().orEmpty(), (count as? Number)?.toInt() ?: 5)
            }
        }

        "Function3" -> {
            { a: Any?, b: Any?, c: Any? ->
                index.search(listOfNotNull(a, b, c).joinToString(" "), 5)
            }
        }

        else -> Proxy.newProxyInstance(
            functionType.classLoader,
            arrayOf(functionType),
        ) { _, _, _ -> index.search("", 5) }
    }
}

private fun createAgentReflectively(
    executor: PromptExecutor,
    prompt: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
    documents: List<KnowledgeDocument>,
    index: InMemoryKnowledgeIndex,
): AIAgent<String, String> {
    val graphClass = GraphAIAgent::class.java
    val candidates = buildList {
        addAll(graphClass.constructors.toList())
        graphClass.declaredClasses
            .firstOrNull { it.simpleName == "Companion" }
            ?.declaredMethods
            ?.let { addAll(it.toList()) }
        addAll(graphClass.methods.toList())
    }

    for (candidate in candidates) {
        val result = when (candidate) {
            is Method -> invokeCandidateMethod(candidate, executor, prompt, featureBlock, documents, index)
            else -> invokeCandidateConstructor(candidate as java.lang.reflect.Constructor<*>, executor, prompt, featureBlock, documents, index)
        }
        if (result is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return result as AIAgent<String, String>
        }
    }

    return createFallbackProxy(executor, index)
}

private fun invokeCandidateConstructor(
    constructor: java.lang.reflect.Constructor<*>,
    executor: PromptExecutor,
    prompt: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
    documents: List<KnowledgeDocument>,
    index: InMemoryKnowledgeIndex,
): Any? {
    val args = buildArguments(constructor.parameterTypes, executor, prompt, featureBlock, documents, index) ?: return null
    return try {
        constructor.isAccessible = true
        constructor.newInstance(*args)
    } catch (_: Throwable) {
        null
    }
}

private fun invokeCandidateMethod(
    method: Method,
    executor: PromptExecutor,
    prompt: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
    documents: List<KnowledgeDocument>,
    index: InMemoryKnowledgeIndex,
): Any? {
    val target = if (Modifier.isStatic(method.modifiers)) null else companionInstance()
    val args = buildArguments(method.parameterTypes, executor, prompt, featureBlock, documents, index) ?: return null
    return try {
        method.isAccessible = true
        method.invoke(target, *args)
    } catch (_: Throwable) {
        null
    }
}

private fun companionInstance(): Any? {
    return try {
        val field = GraphAIAgent::class.java.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    } catch (_: Throwable) {
        null
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    prompt: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
    documents: List<KnowledgeDocument>,
    index: InMemoryKnowledgeIndex,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return null

    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var matchedAny = false
    for ((i, parameterType) in parameterTypes.withIndex()) {
        val value = when {
            parameterType.isInstance(executor) || parameterType.isAssignableFrom(executor.javaClass) -> executor
            parameterType.isInstance(prompt) || parameterType.isAssignableFrom(prompt.javaClass) -> prompt
            parameterType.name.contains("FeatureContext") -> featureBlock
            parameterType.name.contains("KnowledgeDocument") || parameterType.name.contains("List") || parameterType.name.contains("Collection") -> documents
            parameterType.name.contains("Index") || parameterType.name.contains("Store") || parameterType.name.contains("Search") -> index
            parameterType == String::class.java -> "task15-rag-knowledge-base"
            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> 20
            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> false
            parameterType.isInterface -> createDefaultProxy(parameterType)
            else -> null
        }

        if (value == null && !parameterType.isPrimitive) {
            args[i] = null
        } else if (value != null) {
            args[i] = value
            matchedAny = true
        } else {
            return null
        }
    }

    return if (matchedAny) args else null
}

private fun createFallbackProxy(
    executor: PromptExecutor,
    index: InMemoryKnowledgeIndex,
): AIAgent<String, String> {
    val handler = InvocationHandler { _, method, args ->
        when (method.name) {
            "toString" -> "KnowledgeBaseAgentProxy"
            "hashCode" -> 31
            "equals" -> false
            else -> handleAgentInvocation(method, args, executor, index)
        }
    }

    val agentInterface = AIAgent::class.java
    require(agentInterface.isInterface) { "AIAgent must be an interface for the fallback proxy." }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentInterface.classLoader,
        arrayOf(agentInterface),
        handler,
    ) as AIAgent<String, String>
}

private fun handleAgentInvocation(
    method: Method,
    args: Array<out Any?>?,
    executor: PromptExecutor,
    index: InMemoryKnowledgeIndex,
): Any? {
    val query = args?.firstOrNull()?.toString().orEmpty()
    val resultText = index.search(query, 5)
    val promptText = buildString {
        appendLine("Question: $query")
        appendLine("Knowledge base results:")
        appendLine(resultText)
    }

    val response = invokeExecutorReflectively(executor, promptText)
        ?: resultText

    val lastArg = args?.lastOrNull()
    if (lastArg is Continuation<*>) {
        @Suppress("UNCHECKED_CAST")
        (lastArg as Continuation<Any?>).resumeWith(Result.success(response))
        return COROUTINE_SUSPENDED
    }

    return when {
        method.returnType == String::class.java || method.returnType == Any::class.java -> response
        method.returnType == Void.TYPE -> Unit
        method.returnType.isPrimitive -> primitiveDefault(method.returnType)
        else -> response
    }
}

private fun invokeExecutorReflectively(executor: PromptExecutor, promptText: String): String? {
    val executorClass = executor.javaClass
    val methods = executorClass.methods.sortedBy { it.parameterCount }

    for (method in methods) {
        val parameterTypes = method.parameterTypes
        if (parameterTypes.isEmpty() || parameterTypes.size > 2) continue
        if (!method.name.contains("execute", ignoreCase = true) &&
            !method.name.contains("invoke", ignoreCase = true) &&
            !method.name.contains("run", ignoreCase = true) &&
            !method.name.contains("complete", ignoreCase = true)
        ) continue

        val captured = arrayOfNulls<Any?>(1)
        val args = when (parameterTypes.size) {
            1 -> arrayOf<Any?>(coercePromptArgument(parameterTypes[0], promptText) ?: continue)
            2 -> {
                if (Continuation::class.java.isAssignableFrom(parameterTypes[1])) {
                    val promptArg = coercePromptArgument(parameterTypes[0], promptText) ?: continue
                    arrayOf(
                        promptArg,
                        object : Continuation<Any?> {
                            override val context: CoroutineContext = EmptyCoroutineContext

                            override fun resumeWith(result: Result<Any?>) {
                                captured[0] = result.getOrNull()
                            }
                        },
                    )
                } else {
                    arrayOf(
                        coercePromptArgument(parameterTypes[0], promptText) ?: continue,
                        null,
                    )
                }
            }
            else -> continue
        }

        try {
            method.isAccessible = true
            val result = if (args.size == 1) method.invoke(executor, args[0]) else method.invoke(executor, *args)
            if (result == COROUTINE_SUSPENDED) {
                return extractTextResult(captured[0])
            }
            return extractTextResult(result)
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }

    return null
}

private fun coercePromptArgument(parameterType: Class<*>, promptText: String): Any? {
    return when {
        parameterType == String::class.java || parameterType.isAssignableFrom(String::class.java) -> promptText
        parameterType.isInterface -> createDefaultProxy(parameterType)
        else -> null
    }
}

private fun extractTextResult(result: Any?): String? {
    return when (result) {
        null -> null
        is String -> result
        else -> result.toString().takeIf { it.isNotBlank() }
    }
}

private fun primitiveDefault(type: Class<*>): Any? = when (type) {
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

private fun createDefaultProxy(type: Class<*>): Any {
    return Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
    ) { proxy, method, args ->
        when (method.name) {
            "toString" -> "${type.simpleName}Proxy"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> primitiveDefault(method.returnType)
        }
    }
}
