package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import kotlinx.serialization.Serializable
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class KnowledgeBaseIndex(documents: List<KnowledgeDocument>) {
    private data class EmbeddedDocument(
        val document: KnowledgeDocument,
        val vector: DoubleArray,
        val norm: Double,
    )

    private val vocabulary: List<String>
    private val entries: List<EmbeddedDocument>

    init {
        val tokens = documents.asSequence()
            .flatMap { tokenize("${it.id} ${it.text}").asSequence() }
            .distinct()
            .sorted()
            .toList()

        vocabulary = tokens
        entries = documents.map { doc ->
            val vector = embed("${doc.id} ${doc.text}")
            EmbeddedDocument(
                document = doc,
                vector = vector,
                norm = vectorNorm(vector),
            )
        }
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (count <= 0) return emptyList()

        val queryVector = embed(query)
        val queryNorm = vectorNorm(queryVector)
        if (queryNorm == 0.0) return emptyList()

        return entries.asSequence()
            .map { entry ->
                val score = cosineSimilarity(queryVector, queryNorm, entry.vector, entry.norm)
                entry.document to score
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedByDescending { (_, score) -> score }
            .take(count)
            .map { (document, _) -> document }
            .toList()
    }

    private fun embed(text: String): DoubleArray {
        if (vocabulary.isEmpty()) return DoubleArray(0)

        val counts = tokenize(text).groupingBy { it }.eachCount()
        return DoubleArray(vocabulary.size) { index ->
            counts[vocabulary[index]]?.toDouble() ?: 0.0
        }
    }

    private fun cosineSimilarity(
        left: DoubleArray,
        leftNorm: Double,
        right: DoubleArray,
        rightNorm: Double,
    ): Double {
        if (leftNorm == 0.0 || rightNorm == 0.0) return 0.0

        var dot = 0.0
        for (index in left.indices) {
            dot += left[index] * right[index]
        }
        return dot / (leftNorm * rightNorm)
    }

    private fun vectorNorm(vector: DoubleArray): Double {
        var sum = 0.0
        for (value in vector) {
            sum += value * value
        }
        return sqrt(sum)
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
}

private class SearchKnowledgeBaseTool(
    private val index: KnowledgeBaseIndex,
) : SimpleTool<SearchKnowledgeBaseTool.Args>(
    argsSerializer = Args.serializer(),
    name = "search_knowledge_base",
    description = "Search the in-memory knowledge base for relevant documents.",
) {
    @Serializable
    data class Args(
        val query: String,
        val count: Int,
    )

    override suspend fun execute(args: Args): String {
        val results = index.search(args.query, args.count)
        if (results.isEmpty()) return "No relevant documents"

        return results.joinToString(separator = "\n\n") { document ->
            "${document.id}: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)
    val toolRegistry = ToolRegistry {
        tool(SearchKnowledgeBaseTool(index))
    }

    val strategy = chatAgentStrategy()
    val systemPrompt = """
        You answer questions using the supplied knowledge base.
        Use the search_knowledge_base tool whenever retrieval is needed.
        Base your final answer only on the tool results.
    """.trimIndent()

    val agent = createAgentReflectively(
        executor = executor,
        strategy = strategy,
        toolRegistry = toolRegistry,
        systemPrompt = systemPrompt,
        maxIterations = 8,
        installExtraFeatures = installExtraFeatures,
    )

    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createAgentReflectively(
    executor: PromptExecutor,
    strategy: Any,
    toolRegistry: ToolRegistry,
    systemPrompt: String,
    maxIterations: Int,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val agentClass = AIAgent::class.java
    val llmModel = extractModelFromExecutor(executor)
    val candidateTemplate = listOf(
        executor,
        llmModel,
        strategy,
        toolRegistry,
        systemPrompt,
        "koogbench-task15",
        maxIterations,
        1,
        0.0,
        installExtraFeatures,
    )

    for (constructor in agentClass.constructors.sortedByDescending { it.parameterCount }) {
        val candidateValues = candidateTemplate.toMutableList()
        val args = ArrayList<Any?>()
        var accepted = true

        for (parameterType in constructor.parameterTypes) {
            val candidateIndex = candidateValues.indexOfFirst { candidate ->
                candidate != null && parameterType.isAssignableFrom(candidate.javaClass)
            }

            val value = if (candidateIndex >= 0) {
                candidateValues.removeAt(candidateIndex)
            } else when {
                parameterType == java.lang.Integer.TYPE -> maxIterations
                parameterType == java.lang.Double.TYPE -> 0.0
                parameterType == java.lang.Boolean.TYPE -> false
                parameterType.isPrimitive -> null
                else -> null
            }

            if (value == null && parameterType.isPrimitive) {
                accepted = false
                break
            }

            args += value
        }

        if (!accepted) continue

        try {
            val agent = constructor.newInstance(*args.toTypedArray())
            attachExtraFeaturesIfPossible(agent, installExtraFeatures)
            return agent
        } catch (_: Throwable) {
            // Try the next available constructor signature.
        }
    }

    error("Unable to construct AIAgent with the available Koog runtime")
}

private fun attachExtraFeaturesIfPossible(
    agent: Any,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    for (method in agent::class.java.methods) {
        if (!method.name.contains("feature", ignoreCase = true) &&
            !method.name.contains("install", ignoreCase = true)
        ) {
            continue
        }

        val parameters = method.parameterTypes
        if (parameters.size != 1) continue
        if (!parameters[0].isAssignableFrom(installExtraFeatures.javaClass)) continue

        runCatching {
            method.isAccessible = true
            method.invoke(agent, installExtraFeatures)
        }.getOrNull()
        if (method.name.contains("install", ignoreCase = true)) return
    }
}

private fun extractModelFromExecutor(executor: PromptExecutor): LLModel? {
    var runtimeClass: Class<*>? = executor::class.java

    while (runtimeClass != null) {
        for (method in runtimeClass.declaredMethods) {
            if (method.parameterCount == 0 && LLModel::class.java.isAssignableFrom(method.returnType)) {
                method.isAccessible = true
                val model = runCatching { method.invoke(executor) as? LLModel }.getOrNull()
                if (model != null) return model
            }
        }

        for (field in runtimeClass.declaredFields) {
            if (LLModel::class.java.isAssignableFrom(field.type)) {
                field.isAccessible = true
                val model = runCatching { field.get(executor) as? LLModel }.getOrNull()
                if (model != null) return model
            }
        }

        runtimeClass = runtimeClass.superclass
    }

    return null
}
