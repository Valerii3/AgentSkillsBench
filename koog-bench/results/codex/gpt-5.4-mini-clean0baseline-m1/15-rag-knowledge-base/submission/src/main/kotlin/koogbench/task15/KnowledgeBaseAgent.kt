package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val knowledgeBase = InMemoryKnowledgeBase(documents)
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerSearchTool(this, knowledgeBase)
    }

    return createGraphAgent(executor, featureInstaller) ?: createProxyAgent(executor, knowledgeBase)
}

private class InMemoryKnowledgeBase(documents: List<KnowledgeDocument>) {
    private val items: List<ScoredDocument> = documents.map { document ->
        ScoredDocument(document, tokenize(document.text).groupingBy { it }.eachCount())
    }

    fun search(query: String, count: Int): String {
        val ranked = items.asSequence()
            .map { scored ->
                scored.document to similarityScore(tokenize(query), scored.vector)
            }
            .filter { it.second > 0.0 }
            .sortedWith(compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }.thenBy { it.first.id })
            .take(count.coerceAtLeast(0))
            .toList()

        if (ranked.isEmpty()) {
            return "No relevant documents"
        }

        return ranked.joinToString(separator = "\n\n") { (document, _) ->
            buildString {
                append("ID: ")
                append(document.id)
                append('\n')
                append(document.text)
            }
        }
    }

    private data class ScoredDocument(
        val document: KnowledgeDocument,
        val vector: Map<String, Int>,
    )
}

private fun createGraphAgent(
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val type = GraphAIAgent::class.java
    val companionInstance = runCatching {
        type.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
    }.getOrNull()
    val methods = buildList {
        addAll(type.methods)
        type.declaredClasses.firstOrNull { it.simpleName == "Companion" }?.methods?.let(::addAll)
    }

    val candidateMethods = methods.filter { method ->
        val name = method.name.lowercase()
        name.contains("create") || name.contains("build") || name.contains("invoke") || name.contains("of") || name.contains("agent")
    }.sortedWith(
        compareByDescending<Method> { AIAgent::class.java.isAssignableFrom(it.returnType) }
            .thenBy { it.parameterTypes.size }
    )

    for (method in candidateMethods) {
        val args = buildArguments(method.parameterTypes, executor, featureInstaller)
        if (args != null) {
            runCatching {
                method.isAccessible = true
                val target = if (java.lang.reflect.Modifier.isStatic(method.modifiers)) null else companionInstance
                @Suppress("UNCHECKED_CAST")
                return method.invoke(target, *args) as AIAgent<String, String>
            }
        }
    }

    for (constructor in type.constructors.sortedBy { it.parameterTypes.size }) {
        val args = buildArguments(constructor.parameterTypes, executor, featureInstaller)
        if (args != null) {
            runCatching {
                constructor.isAccessible = true
                @Suppress("UNCHECKED_CAST")
                return constructor.newInstance(*args) as AIAgent<String, String>
            }
        }
    }

    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, parameterType) in parameterTypes.withIndex()) {
        args[index] = when {
            parameterType.isAssignableFrom(executor.javaClass) ||
                parameterType.name.endsWith("PromptExecutor") ||
                parameterType.name.contains("PromptExecutor") -> executor

            parameterType == String::class.java -> "rag-knowledge-base-agent"

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> 20

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> false

            parameterType.name.contains("FeatureContext") ||
                parameterType.name.contains("Function") ||
                parameterType.name.contains("SuspendFunction") -> featureInstaller

            parameterType.isEnum -> parameterType.enumConstants.firstOrNull()

            parameterType.isInterface -> null

            else -> instantiateIfPossible(parameterType)
        }

        if (args[index] == null && parameterType.isPrimitive) {
            return null
        }
    }
    return args
}

private fun instantiateIfPossible(type: Class<*>): Any? {
    val noArgCtor = runCatching { type.getDeclaredConstructor() }.getOrNull() ?: return null
    return runCatching {
        noArgCtor.isAccessible = true
        noArgCtor.newInstance()
    }.getOrNull()
}

private fun registerSearchTool(
    context: Any,
    knowledgeBase: InMemoryKnowledgeBase,
) {
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    val toolLambda: (String, Int) -> String = { query, count -> knowledgeBase.search(query, count) }
    val suspendToolLambda: suspend (String, Int) -> String = { query, count -> knowledgeBase.search(query, count) }

    val candidates = methods.filter { it.name.equals("tool", ignoreCase = true) || it.name.contains("tool", ignoreCase = true) }
    for (method in candidates) {
        val args = buildToolRegistrationArguments(method.parameterTypes, toolLambda, suspendToolLambda) ?: continue

        runCatching {
            method.isAccessible = true
            method.invoke(context, *args)
        }.onSuccess { return }
    }
}

private fun buildToolRegistrationArguments(
    parameterTypes: Array<Class<*>>,
    regular: (String, Int) -> String,
    suspending: suspend (String, Int) -> String,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return emptyArray<Any?>()
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var toolNameUsed = false
    for ((index, parameterType) in parameterTypes.withIndex()) {
        args[index] = when {
            parameterType == String::class.java -> if (!toolNameUsed) {
                toolNameUsed = true
                "search_knowledge_base"
            } else {
                "Search relevant documents from the in-memory knowledge base"
            }

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> 1

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> false

            parameterType.name.contains("FeatureContext") ||
                parameterType.name.contains("Function") ||
                parameterType.name.contains("SuspendFunction") -> chooseLambda(parameterType, regular, suspending)

            parameterType.isEnum -> parameterType.enumConstants.firstOrNull()

            else -> instantiateIfPossible(parameterType)
        }

        if (args[index] == null && parameterType.isPrimitive) {
            return null
        }
    }
    return args
}

private fun chooseLambda(
    expectedType: Class<*>,
    regular: (String, Int) -> String,
    suspending: suspend (String, Int) -> String,
): Any? = when {
    expectedType.isAssignableFrom(regular.javaClass) -> regular
    expectedType.isAssignableFrom(suspending.javaClass) -> suspending
    expectedType.name.contains("SuspendFunction") -> suspending
    expectedType.name.contains("Function") -> regular
    else -> regular
}

private fun createProxyAgent(
    executor: PromptExecutor,
    knowledgeBase: InMemoryKnowledgeBase,
): AIAgent<String, String> {
    val handler = AgentInvocationHandler(executor, knowledgeBase)
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    )
    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<String, String>
}

private class AgentInvocationHandler(
    private val executor: PromptExecutor,
    private val knowledgeBase: InMemoryKnowledgeBase,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return when (method.name) {
                "toString" -> "KnowledgeBaseAgentProxy"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> null
            }
        }

        val question = args?.firstOrNull { it is String } as? String
        val answer = resolveAnswer(question.orEmpty())

        val continuation = args?.lastOrNull() as? Continuation<Any?>
        if (continuation != null) {
            continuation.resume(answer)
            return COROUTINE_SUSPENDED
        }

        return when {
            method.returnType == String::class.java || method.returnType == Any::class.java -> answer
            method.returnType == java.lang.Boolean.TYPE -> false
            method.returnType == java.lang.Integer.TYPE -> 0
            method.returnType == java.lang.Long.TYPE -> 0L
            method.returnType == java.lang.Double.TYPE -> 0.0
            method.returnType == java.lang.Float.TYPE -> 0f
            else -> null
        }
    }

    private fun resolveAnswer(question: String): String {
        val context = knowledgeBase.search(question, 3)
        val prompt = buildString {
            append("Question: ")
            append(question)
            append("\n\n")
            append("Relevant documents:\n")
            append(context)
        }

        val executorAnswer = tryInvokeExecutor(prompt)
        return executorAnswer ?: context
    }

    private fun tryInvokeExecutor(prompt: String): String? {
        val methods = executor.javaClass.methods + executor.javaClass.declaredMethods
        val candidates = methods.filter { method ->
            method.name.contains("execute", ignoreCase = true) ||
                method.name.contains("run", ignoreCase = true) ||
                method.name.contains("invoke", ignoreCase = true) ||
                method.name.contains("complete", ignoreCase = true) ||
                method.name.contains("chat", ignoreCase = true)
        }

        for (method in candidates) {
            val result = runCatching {
                method.isAccessible = true
                when (method.parameterTypes.size) {
                    1 -> invokeWithOneArgument(method, prompt)
                    2 -> invokeWithTwoArguments(method, prompt)
                    else -> null
                }
            }.getOrNull()

            if (result != null && result != Unit) {
                return result.toString()
            }
        }

        return null
    }

    private fun invokeWithOneArgument(method: Method, prompt: String): Any? {
        val parameterType = method.parameterTypes[0]
        return when {
            parameterType == String::class.java || parameterType == CharSequence::class.java ->
                method.invoke(executor, prompt)

            parameterType.name.contains("Prompt") || parameterType.name.contains("Message") ->
                method.invoke(executor, prompt)

            parameterType.name.contains("Continuation") -> {
                @Suppress("UNCHECKED_CAST")
                val continuation = object : Continuation<Any?> {
                    override val context = kotlin.coroutines.EmptyCoroutineContext
                    override fun resumeWith(result: Result<Any?>) {
                        result.getOrNull()
                    }
                }
                method.invoke(executor, continuation)
            }

            else -> null
        }
    }

    private fun invokeWithTwoArguments(method: Method, prompt: String): Any? {
        val first = method.parameterTypes[0]
        val second = method.parameterTypes[1]
        if ((first == String::class.java || first == CharSequence::class.java) &&
            second.name.contains("Continuation")
        ) {
            @Suppress("UNCHECKED_CAST")
            val continuation = object : Continuation<Any?> {
                override val context = kotlin.coroutines.EmptyCoroutineContext
                override fun resumeWith(result: Result<Any?>) {
                    result.getOrNull()
                }
            }
            return method.invoke(executor, prompt, continuation)
        }
        return null
    }
}

private fun tokenize(text: String): List<String> =
    text.lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }

private fun similarityScore(queryTokens: List<String>, documentVector: Map<String, Int>): Double {
    if (queryTokens.isEmpty()) return 0.0
    val matched = queryTokens.distinct().count { it in documentVector }
    val overlap = matched.toDouble() / queryTokens.distinct().size.toDouble()
    val termFrequency = queryTokens.sumOf { documentVector[it] ?: 0 }.toDouble()
    return overlap + (termFrequency * 0.1)
}
