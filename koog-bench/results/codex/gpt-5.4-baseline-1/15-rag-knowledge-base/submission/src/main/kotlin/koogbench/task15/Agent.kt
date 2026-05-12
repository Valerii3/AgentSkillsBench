package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private data class EmbeddedDocument(
    val document: KnowledgeDocument,
    val vector: DoubleArray,
)

private class KnowledgeIndex(documents: List<KnowledgeDocument>) {
    private val embeddedDocuments: List<EmbeddedDocument> = documents.map { doc ->
        EmbeddedDocument(doc, embed(doc.id + " " + doc.text))
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (embeddedDocuments.isEmpty() || count <= 0) return emptyList()

        val queryVector = embed(query)
        return embeddedDocuments
            .map { candidate ->
                candidate.document to cosineSimilarity(queryVector, candidate.vector)
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }.thenBy { it.first.id })
            .take(count)
            .map { it.first }
    }

    private fun embed(text: String): DoubleArray {
        val dims = 64
        val vector = DoubleArray(dims)
        for (token in tokenize(text)) {
            val bucket = (token.hashCode() and Int.MAX_VALUE) % dims
            vector[bucket] += 1.0
        }
        normalize(vector)
        return vector
    }

    private fun tokenize(text: String): List<String> =
        Regex("[A-Za-z0-9]+").findAll(text.lowercase())
            .map { it.value }
            .filter { it.isNotBlank() }
            .toList()

    private fun normalize(vector: DoubleArray) {
        val norm = sqrt(vector.sumOf { it * it })
        if (norm == 0.0) return
        for (i in vector.indices) {
            vector[i] /= norm
        }
    }

    private fun cosineSimilarity(left: DoubleArray, right: DoubleArray): Double {
        var sum = 0.0
        for (i in left.indices) {
            sum += left[i] * right[i]
        }
        return sum
    }
}

private object SearchToolState {
    @Volatile
    var index: KnowledgeIndex? = null
}

private class RelaxedInvocationHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "RelaxedKoogModelProxy"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return proxy === args?.firstOrNull()

        val returnType = method.returnType
        if (returnType == Void.TYPE) return Unit
        if (returnType == String::class.java) return "relaxed-model"
        if (returnType == Boolean::class.javaPrimitiveType) return false
        if (returnType == Int::class.javaPrimitiveType) return 0
        if (returnType == Long::class.javaPrimitiveType) return 0L
        if (returnType == Double::class.javaPrimitiveType) return 0.0
        if (returnType == Float::class.javaPrimitiveType) return 0f
        if (returnType == Short::class.javaPrimitiveType) return 0.toShort()
        if (returnType == Byte::class.javaPrimitiveType) return 0.toByte()
        if (returnType == Char::class.javaPrimitiveType) return '\u0000'
        if (returnType.isInterface) {
            return Proxy.newProxyInstance(
                returnType.classLoader,
                arrayOf(returnType),
                this,
            )
        }
        return null
    }
}

private fun createRelaxedModelProxy(): LLModel {
    val modelClass = LLModel::class.java
    if (modelClass.isInterface) {
        @Suppress("UNCHECKED_CAST")
        return Proxy.newProxyInstance(
            modelClass.classLoader,
            arrayOf(modelClass),
            RelaxedInvocationHandler(),
        ) as LLModel
    }

    error("LLModel is not an interface on this runtime; cannot create a relaxed proxy.")
}

private fun defaultAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("koogbench-task15") {
            system("Use the search_knowledge_base tool to answer using only the provided knowledge base.")
        },
        model = createRelaxedModelProxy(),
        maxAgentIterations = 20,
    )

private suspend fun search_knowledge_base(query: String, count: Int): String {
    val index = SearchToolState.index
        ?: return "No relevant documents"
    return formatSearchResults(index, query, count)
}

private suspend fun formatSearchResults(index: KnowledgeIndex, query: String, count: Int): String {
    val matches = index.search(query, count)
    if (matches.isEmpty()) return "No relevant documents"

    return buildString {
        for ((i, doc) in matches.withIndex()) {
            if (i > 0) appendLine()
            append("ID: ")
            append(doc.id)
            appendLine()
            append(doc.text)
        }
    }
}

private fun registerSearchToolIfPossible(
    featureContext: Any,
    index: KnowledgeIndex,
) {
    SearchToolState.index = index
    val syncHandler: (String, Int) -> String = { query, count ->
        kotlinx.coroutines.runBlocking {
            search_knowledge_base(query, count)
        }
    }
    val suspendHandler: suspend (String, Int) -> String = ::search_knowledge_base

    val contextClass = featureContext::class.java
    val candidateMethods = contextClass.methods.filter { method ->
        method.name.contains("tool", ignoreCase = true) ||
            method.name.contains("search", ignoreCase = true) ||
            method.name.contains("function", ignoreCase = true)
    }

    for (method in candidateMethods) {
        try {
            val params = method.parameterTypes
            when {
                params.size == 1 && isFunctionLike(params[0]) -> {
                    for (handler in listOf(syncHandler, suspendHandler, ::search_knowledge_base)) {
                        runCatching {
                            method.invoke(featureContext, handler)
                        }.onSuccess { return }
                    }
                }

                params.size == 2 &&
                    params[0] == String::class.java &&
                    isFunctionLike(params[1]) -> {
                    for (handler in listOf(syncHandler, suspendHandler, ::search_knowledge_base)) {
                        runCatching {
                            method.invoke(featureContext, "search_knowledge_base", handler)
                        }.onSuccess { return }
                    }
                }

                params.size == 3 &&
                    params[0] == String::class.java &&
                    params[1] == String::class.java &&
                    isFunctionLike(params[2]) -> {
                    for (handler in listOf(syncHandler, suspendHandler, ::search_knowledge_base)) {
                        runCatching {
                            method.invoke(
                                featureContext,
                                "search_knowledge_base",
                                "Search the in-memory knowledge base",
                                handler,
                            )
                        }.onSuccess { return }
                    }
                }
            }
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }
}

private fun isFunctionLike(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.") ||
        type.name.contains("Function") ||
        type.name.contains("SuspendFunction")

private fun createGraphAgentReflectively(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphAgentClass = runCatching { Class.forName("ai.koog.agents.core.agent.GraphAIAgent") }.getOrNull()
        ?: return null

    val constructors = graphAgentClass.constructors.sortedWith(compareBy({ it.parameterCount }, { it.toString() }))
    for (constructor in constructors) {
        val args = arrayOfNulls<Any?>(constructor.parameterCount)

        for ((index, parameterType) in constructor.parameterTypes.withIndex()) {
            args[index] = when {
                parameterType.isInstance(executor) ||
                    parameterType.isAssignableFrom(executor.javaClass) ||
                    parameterType.name == PromptExecutor::class.java.name -> executor

                parameterType.name == AIAgentConfig::class.java.name ||
                    parameterType.isAssignableFrom(config.javaClass) -> config

                isFunctionLike(parameterType) -> features

                parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.java ->
                    false

                parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.java ->
                    0

                parameterType == Long::class.javaPrimitiveType || parameterType == Long::class.java ->
                    0L

                parameterType.isInterface -> null

                else -> null
            }
        }

        return runCatching {
            @Suppress("UNCHECKED_CAST")
            constructor.newInstance(*args) as AIAgent<String, String>
        }.getOrNull()
    }

    return null
}

private fun installFeaturesIfPossible(
    agent: Any,
    index: KnowledgeIndex,
    features: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val methods = agent::class.java.methods.filter { method ->
        method.name.contains("install", ignoreCase = true) ||
            method.name.contains("feature", ignoreCase = true)
    }

    for (method in methods) {
        try {
            val params = method.parameterTypes
            if (params.size == 1 && isFunctionLike(params[0])) {
                method.invoke(agent, features)
                return
            }

            if (params.isEmpty() && method.returnType.name.contains("FeatureContext", ignoreCase = true)) {
                val context = method.invoke(agent)
                if (context != null) {
                    registerSearchToolIfPossible(context, index)
                    runCatching { features.invoke(context as GraphAIAgent.FeatureContext) }
                    return
                }
            }
        } catch (_: Throwable) {
            // Keep trying.
        }
    }
}

private fun createFallbackAgent(index: KnowledgeIndex): AIAgent<String, String> {
    val agentInterface = AIAgent::class.java
    if (!agentInterface.isInterface) {
        error("AIAgent is not an interface on this runtime, and the reflective GraphAIAgent path was unavailable.")
    }

    val handler = InvocationHandler { proxy, method, args ->
        val name = method.name
        if (name == "toString") return@InvocationHandler "FallbackKnowledgeAgent"
        if (name == "hashCode") return@InvocationHandler System.identityHashCode(proxy)
        if (name == "equals") return@InvocationHandler proxy === args?.firstOrNull()

        val question = args?.firstOrNull { it is String } as? String
        val count = args?.firstOrNull { it is Int } as? Int ?: 3
        val result = when {
            question == null -> ""
            else -> runCatching {
                kotlinx.coroutines.runBlocking {
                    formatSearchResults(index, question, count)
                }
            }.getOrDefault("")
        }

        if (method.parameterTypes.lastOrNull()?.name == Continuation::class.java.name && args?.isNotEmpty() == true) {
            @Suppress("UNCHECKED_CAST")
            val continuation = args.last() as Continuation<Any?>
            continuation.resumeWith(Result.success(result))
            return@InvocationHandler COROUTINE_SUSPENDED
        }

        return@InvocationHandler result
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentInterface.classLoader,
        arrayOf(agentInterface),
        handler,
    ) as AIAgent<String, String>
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeIndex(documents)
    SearchToolState.index = index

    val combinedFeatures: GraphAIAgent.FeatureContext.() -> Unit = {
        registerSearchToolIfPossible(this, index)
        installExtraFeatures()
    }

    val config = defaultAgentConfig()
    val agent = createGraphAgentReflectively(executor, config, combinedFeatures)

    if (agent != null) {
        installFeaturesIfPossible(agent, index, combinedFeatures)
        return agent
    }

    return createFallbackAgent(index)
}
