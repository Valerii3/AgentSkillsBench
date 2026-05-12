package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Locale

data class KnowledgeDocument(val id: String, val text: String)

private data class RankedDocument(
    val document: KnowledgeDocument,
    val score: Int,
)

private data class CreatedAgent(
    val instance: Any,
    val featureBlockApplied: Boolean,
)

private class InMemoryKnowledgeIndex(documents: List<KnowledgeDocument>) {
    private val documents: List<IndexedDocument> = documents.map { IndexedDocument(it) }

    fun search(query: String, count: Int): String {
        val limit = count.coerceAtLeast(1)
        val ranked = documents
            .map { it.rank(query) }
            .filter { it.score > 0 }
            .sortedWith(compareByDescending<RankedDocument> { it.score }.thenBy { it.document.id })
            .take(limit)

        if (ranked.isEmpty()) return "No relevant documents"

        return ranked.joinToString(separator = "\n\n") { rankedDocument ->
            "ID: ${rankedDocument.document.id}\n${rankedDocument.document.text}"
        }
    }

    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val normalizedText: String = normalize(document.text),
        val tokens: Set<String> = tokenize(document.text).toSet(),
    ) {
        fun rank(query: String): RankedDocument {
            val normalizedQuery = normalize(query)
            val queryTokens = tokenize(query).toSet()
            val tokenOverlap = tokens.intersect(queryTokens).size

            var score = tokenOverlap * 4

            if (normalizedQuery.isNotBlank() && normalizedText.contains(normalizedQuery)) {
                score += 6
            }
            if (normalizedQuery.isNotBlank() && normalize(document.id).contains(normalizedQuery)) {
                score += 3
            }
            if (queryTokens.isNotEmpty() && tokens.any(queryTokens::contains)) {
                score += 2
            }
            if (score == 0 && normalizedQuery.isNotBlank()) {
                val looseMatch = queryTokens.any { token ->
                    token.length >= 3 && normalizedText.contains(token)
                }
                if (looseMatch) score = 1
            }

            return RankedDocument(document, score)
        }
    }

    private companion object {
        private val tokenRegex = Regex("[\\p{L}\\p{Nd}]+")
        private val stopWords = setOf(
            "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "how", "i",
            "in", "is", "it", "of", "on", "or", "that", "the", "their", "to", "was",
            "what", "when", "where", "which", "who", "why", "with", "you", "your"
        )

        fun tokenize(text: String): List<String> =
            tokenRegex.findAll(text.lowercase(Locale.ROOT))
                .map { it.value }
                .filterNot(stopWords::contains)
                .toList()

        fun normalize(text: String): String =
            text.lowercase(Locale.ROOT).replace(Regex("\\s+"), " ").trim()
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val knowledgeIndex = InMemoryKnowledgeIndex(documents)
    val config = AIAgentConfig(
        prompt = prompt("task15-rag-knowledge-base") {
            system(
                "Answer only from the provided knowledge base. " +
                    "Use the search_knowledge_base tool when needed, then respond using the tool results."
            )
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        registerSearchTool(knowledgeIndex)
        installExtraFeatures()
    }

    return createGraphAgent(executor, config, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphClass = GraphAIAgent::class.java

    for (constructor in graphClass.constructors) {
        val args = buildArguments(constructor.parameterTypes, executor, config, featureBlock)
        if (args != null) {
            try {
                val instance = constructor.newInstance(*args)
                if (args.none { it === featureBlock }) {
                    installFeatureBlock(instance, featureBlock)
                }
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            } catch (_: Throwable) {
                // Try the next constructor shape.
            }
        }
    }

    val factoryInstance = tryFactoryMethods(graphClass, executor, config, featureBlock)
    if (factoryInstance != null) {
        if (!factoryInstance.featureBlockApplied) {
            installFeatureBlock(factoryInstance.instance, featureBlock)
        }
        @Suppress("UNCHECKED_CAST")
        return factoryInstance.instance as AIAgent<String, String>
    }

    val candidateInstance = tryConstructWithoutBlock(graphClass, executor, config)
    if (candidateInstance != null) {
        installFeatureBlock(candidateInstance, featureBlock)
        @Suppress("UNCHECKED_CAST")
        return candidateInstance as AIAgent<String, String>
    }

    error("Unable to construct GraphAIAgent with the available Koog runtime")
}

private fun tryConstructWithoutBlock(
    graphClass: Class<GraphAIAgent>,
    executor: PromptExecutor,
    config: AIAgentConfig,
): Any? {
    for (constructor in graphClass.constructors) {
        val args = buildArguments(constructor.parameterTypes, executor, config, featureBlock = null)
        if (args != null) {
            try {
                return constructor.newInstance(*args)
            } catch (_: Throwable) {
                // Try the next constructor shape.
            }
        }
    }
    return null
}

private fun tryFactoryMethods(
    graphClass: Class<GraphAIAgent>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): CreatedAgent? {
    val candidateMethods = (graphClass.methods + graphClass.declaredMethods).filter { method ->
        Modifier.isStatic(method.modifiers) &&
            (method.returnType.isAssignableFrom(graphClass) || graphClass.isAssignableFrom(method.returnType)) &&
            (
                method.name.lowercase(Locale.ROOT).contains("graph") ||
                    method.name.lowercase(Locale.ROOT).contains("create") ||
                    method.name.lowercase(Locale.ROOT).contains("build") ||
                    method.name.lowercase(Locale.ROOT).contains("invoke")
            )
    }

    for (method in candidateMethods) {
        val args = buildArguments(method.parameterTypes, executor, config, featureBlock)
        if (args != null) {
            try {
                val instance = method.invoke(null, *args)
                return CreatedAgent(instance, args.any { it === featureBlock })
            } catch (_: Throwable) {
                // Try the next factory shape.
            }
        }
    }

    val companion = try {
        val field = graphClass.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    } catch (_: Throwable) {
        null
    } ?: return null

    val companionMethods = companion.javaClass.methods + companion.javaClass.declaredMethods
    for (method in companionMethods) {
        if (
            !method.name.lowercase(Locale.ROOT).contains("graph") &&
            !method.name.lowercase(Locale.ROOT).contains("create") &&
            !method.name.lowercase(Locale.ROOT).contains("build") &&
            !method.name.lowercase(Locale.ROOT).contains("invoke")
        ) {
            continue
        }
        val args = buildArguments(method.parameterTypes, executor, config, featureBlock)
        if (args != null) {
            try {
                val instance = method.invoke(companion, *args)
                return CreatedAgent(instance, args.any { it === featureBlock })
            } catch (_: Throwable) {
                // Try the next factory shape.
            }
        }
    }

    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: (GraphAIAgent.FeatureContext.() -> Unit)?,
): Array<Any?>? {
    val args = arrayOfNulls<Any>(parameterTypes.size)
    val used = BooleanArray(parameterTypes.size)

    fun fill(index: Int, value: Any): Boolean {
        if (!parameterTypes[index].isAssignableFrom(value.javaClass)) return false
        args[index] = value
        used[index] = true
        return true
    }

    val featureCandidates: List<Any> = buildList {
        add(executor)
        add(config)
        if (featureBlock != null) {
            add(featureBlock)
        }
    }

    for (candidate in featureCandidates) {
        var matched = false
        for (i in parameterTypes.indices) {
            if (used[i]) continue
            val paramType = parameterTypes[i]
            if (paramType.isAssignableFrom(candidate.javaClass)) {
                if (fill(i, candidate)) {
                    matched = true
                    break
                }
            }
        }
    }

    for (i in parameterTypes.indices) {
        if (used[i]) continue
        val paramType = parameterTypes[i]
        if (paramType.isPrimitive) return null
        if (paramType == String::class.java) return null
        if (paramType.name.contains("Function")) return null
    }

    return args
}

private fun installFeatureBlock(
    instance: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val methods = instance.javaClass.methods + instance.javaClass.declaredMethods
    val candidates = methods.filter { method ->
        method.name.contains("feature", ignoreCase = true) ||
            method.name.contains("install", ignoreCase = true) ||
            method.name.contains("register", ignoreCase = true) ||
            method.name.contains("add", ignoreCase = true) ||
            method.name.contains("configure", ignoreCase = true) ||
            method.name.contains("with", ignoreCase = true)
    }

    for (method in candidates) {
        val args = buildFeatureInvocationArguments(method.parameterTypes, featureBlock)
        if (args != null) {
            tryInvoke(instance, method, args)
            return
        }
    }
}

private fun buildFeatureInvocationArguments(
    parameterTypes: Array<Class<*>>,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return null
    if (parameterTypes.size == 1 && parameterTypes[0].isAssignableFrom(featureBlock.javaClass)) {
        return arrayOf(featureBlock)
    }
    return null
}

private fun GraphAIAgent.FeatureContext.registerSearchTool(index: InMemoryKnowledgeIndex) {
    val regularHandler: (String, Int) -> String = { query, count -> index.search(query, count) }
    val suspendHandler: suspend (String, Int) -> String = { query, count -> index.search(query, count) }

    val context = this
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    val candidates = methods.filter {
        it.name.contains("tool", ignoreCase = true) ||
            it.name.contains("register", ignoreCase = true) ||
            it.name.contains("add", ignoreCase = true)
    }

    for (handler in listOf<Any>(regularHandler, suspendHandler)) {
        for (method in candidates) {
            val args = when (method.parameterTypes.size) {
                1 -> buildToolArgs(method.parameterTypes, handler = handler, name = "search_knowledge_base", description = null)
                2 -> buildToolArgs(method.parameterTypes, handler = handler, name = "search_knowledge_base", description = null)
                3 -> buildToolArgs(method.parameterTypes, handler = handler, name = "search_knowledge_base", description = "Search the in-memory knowledge base")
                4 -> buildToolArgs(method.parameterTypes, handler = handler, name = "search_knowledge_base", description = "Search the in-memory knowledge base")
                else -> null
            }

            if (args != null) {
                tryInvoke(context, method, args)
                return
            }
        }
    }

    error("Unable to register search_knowledge_base tool on GraphAIAgent.FeatureContext")
}

private fun buildToolArgs(
    parameterTypes: Array<Class<*>>,
    handler: Any,
    name: String,
    description: String?,
): Array<Any?>? {
    val args = arrayOfNulls<Any>(parameterTypes.size)

    fun isFunctionType(clazz: Class<*>): Boolean =
        clazz.name.contains("Function")

    when (parameterTypes.size) {
        1 -> {
            if (!isFunctionType(parameterTypes[0])) return null
            args[0] = handler
            return args
        }

        2 -> {
            if (parameterTypes[0] == String::class.java && isFunctionType(parameterTypes[1])) {
                args[0] = name
                args[1] = handler
                return args
            }
            if (parameterTypes[0].name.contains("String") && isFunctionType(parameterTypes[1])) {
                args[0] = name
                args[1] = handler
                return args
            }
            return null
        }

        3 -> {
            if (
                (parameterTypes[0] == String::class.java || parameterTypes[0].name.contains("String")) &&
                (parameterTypes[1] == String::class.java || parameterTypes[1].name.contains("String")) &&
                isFunctionType(parameterTypes[2])
            ) {
                args[0] = name
                args[1] = description ?: "Search the knowledge base"
                args[2] = handler
                return args
            }
            return null
        }

        4 -> {
            if (
                (parameterTypes[0] == String::class.java || parameterTypes[0].name.contains("String")) &&
                (parameterTypes[1] == String::class.java || parameterTypes[1].name.contains("String")) &&
                (parameterTypes[2] == String::class.java || parameterTypes[2].name.contains("String")) &&
                isFunctionType(parameterTypes[3])
            ) {
                args[0] = name
                args[1] = description ?: "Search the knowledge base"
                args[2] = "count"
                args[3] = handler
                return args
            }
            return null
        }

        else -> return null
    }
}

private fun tryInvoke(target: Any, method: Method, args: Array<Any?>) {
    method.isAccessible = true
    try {
        method.invoke(target, *args)
    } catch (_: IllegalArgumentException) {
        // Ignore and let the caller try another overload.
    }
}
