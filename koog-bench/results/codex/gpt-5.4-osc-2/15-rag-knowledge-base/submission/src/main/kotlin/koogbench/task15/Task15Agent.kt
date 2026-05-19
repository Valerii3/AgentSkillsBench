package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.TextDocument
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.base.storage.SearchStorage
import ai.koog.rag.base.storage.search.ScoreMetric
import ai.koog.rag.base.storage.search.SearchResult
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.storage.InMemoryTextDocumentEmbeddingStorage
import kotlinx.coroutines.runBlocking
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val embedder = DeterministicTextEmbedder()
    val storage = InMemoryTextDocumentEmbeddingStorage(
        embedder = embedder,
        documentReader = IndexedKnowledgeDocumentProvider,
    )

    val indexedDocuments = documents.map { document ->
        IndexedKnowledgeDocument(
            id = document.id,
            content = document.text,
        )
    }
    storage.add(indexedDocuments)

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt =
            """
            You answer questions using only the provided knowledge base tool.
            Call search_knowledge_base before answering factual questions about the knowledge base.
            Use the tool output as your source of truth.
            If the tool reports "No relevant documents", say that no relevant documents were found.
            """.trimIndent(),
        temperature = 0.0,
        maxIterations = 6,
        installFeatures = {
            installExtraFeatures()
        },
    )
}

data class IndexedKnowledgeDocument(
    override val id: String,
    override val content: String,
    override val metadata: Map<String, Any> = emptyMap(),
) : TextDocument

private object IndexedKnowledgeDocumentProvider :
    DocumentProvider<IndexedKnowledgeDocument, IndexedKnowledgeDocument> {
    override suspend fun document(path: IndexedKnowledgeDocument): IndexedKnowledgeDocument = path

    override suspend fun text(document: IndexedKnowledgeDocument): CharSequence = document.content
}

private class DeterministicTextEmbedder(
    private val dimensions: Int = 256,
) : Embedder {
    override suspend fun embed(text: String): Vector = Vector(embedText(text))

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val first = embedding1.values
        val second = embedding2.values
        val firstMagnitude = magnitude(first)
        val secondMagnitude = magnitude(second)
        if (firstMagnitude == 0.0 || secondMagnitude == 0.0) {
            return 1.0
        }

        var dot = 0.0
        for (index in first.indices) {
            dot += first[index] * second[index]
        }

        val cosineSimilarity = dot / (firstMagnitude * secondMagnitude)
        return 1.0 - cosineSimilarity.coerceIn(-1.0, 1.0)
    }

    private fun embedText(text: String): List<Double> {
        val buckets = DoubleArray(dimensions)
        val tokens = tokenize(text)
        if (tokens.isEmpty()) {
            return buckets.toList()
        }

        for (token in tokens) {
            addFeature(buckets, token, 2.0)
            for (trigram in token.windowed(size = 3, step = 1, partialWindows = false)) {
                addFeature(buckets, "tri:$trigram", 0.75)
            }
        }

        for (index in 0 until tokens.lastIndex) {
            addFeature(buckets, "bi:${tokens[index]}_${tokens[index + 1]}", 1.25)
        }

        val magnitude = magnitude(buckets.asList())
        if (magnitude == 0.0) {
            return buckets.toList()
        }

        for (index in buckets.indices) {
            buckets[index] /= magnitude
        }
        return buckets.toList()
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotEmpty() }

    private fun addFeature(buckets: DoubleArray, feature: String, weight: Double) {
        val bucketIndex = positiveHash(feature) % dimensions
        buckets[bucketIndex] += weight
    }

    private fun positiveHash(value: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (char in value) {
            hash = hash xor char.code
            hash *= 0x01000193
        }
        return hash and Int.MAX_VALUE
    }

    private fun magnitude(values: List<Double>): Double {
        var sum = 0.0
        for (value in values) {
            sum += value * value
        }
        return sqrt(sum)
    }
}

@LLMDescription("Tools for searching the in-memory knowledge base.")
class KnowledgeBaseTools(
    private val storage: SearchStorage<IndexedKnowledgeDocument, SimilaritySearchRequest>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to a query.")
    fun searchKnowledgeBase(
        @LLMDescription("The natural-language query to search for.")
        query: String,
        @LLMDescription("The maximum number of matching documents to return.")
        count: Int,
    ): String = runBlocking {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            return@runBlocking "No relevant documents"
        }

        val limit = count.coerceAtLeast(1)
        val results = storage.search(
            request = SimilaritySearchRequest(queryText = normalizedQuery, limit = limit),
            namespace = null,
        )

        val relevantResults = results.filter(::isRelevant)
        if (relevantResults.isEmpty()) {
            return@runBlocking "No relevant documents"
        }

        relevantResults.joinToString(separator = "\n\n") { result ->
            val document = result.document
            "ID: ${document.id}\nText: ${document.content}"
        }
    }

    private fun isRelevant(result: SearchResult<IndexedKnowledgeDocument>): Boolean =
        when (result.score.metric) {
            ScoreMetric.COSINE_SIMILARITY -> result.score.value >= 0.15
            ScoreMetric.DOT_PRODUCT -> result.score.value > 0.0
            ScoreMetric.BM25, ScoreMetric.HYBRID -> result.score.value > 0.0
            ScoreMetric.COSINE_DISTANCE -> result.score.value <= 0.85
            ScoreMetric.EUCLIDEAN_DISTANCE -> result.score.value <= 1.3
        }
}
