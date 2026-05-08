package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.abs
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val EMBEDDING_DIMENSION = 128
private val TOKEN_PATTERN = Regex("[a-z0-9]+")
private val STOP_WORDS = setOf(
    "a", "an", "and", "are", "as", "at", "be", "but", "by", "for", "from",
    "has", "have", "he", "her", "his", "i", "in", "is", "it", "its", "me",
    "my", "of", "on", "or", "our", "she", "that", "the", "their", "them",
    "then", "there", "these", "they", "this", "to", "was", "we", "were",
    "what", "when", "where", "which", "who", "why", "with", "you", "your",
)

internal class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector = vectorize(text)

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val values1 = embedding1.values
        val values2 = embedding2.values
        val size = minOf(values1.size, values2.size)
        if (size == 0) return 1.0

        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0
        for (index in 0 until size) {
            val left = values1[index]
            val right = values2[index]
            dot += left * right
            norm1 += left * left
            norm2 += right * right
        }

        if (norm1 == 0.0 && norm2 == 0.0) return 0.0
        if (norm1 == 0.0 || norm2 == 0.0) return 1.0

        val cosine = dot / (sqrt(norm1) * sqrt(norm2))
        return 1.0 - cosine.coerceIn(-1.0, 1.0)
    }

    private fun vectorize(text: String): Vector {
        val values = DoubleArray(EMBEDDING_DIMENSION)
        tokenize(text).forEach { token ->
            val index = positiveHash(token) % EMBEDDING_DIMENSION
            values[index] += 1.0
        }

        val norm = sqrt(values.sumOf { it * it })
        if (norm > 0.0) {
            for (index in values.indices) {
                values[index] /= norm
            }
        }

        return Vector(values.toList())
    }

    private fun tokenize(text: String): List<String> =
        TOKEN_PATTERN.findAll(text.lowercase())
            .map { it.value }
            .filterNot { it in STOP_WORDS }
            .toList()

    private fun positiveHash(token: String): Int {
        val hash = token.hashCode()
        return if (hash == Int.MIN_VALUE) 0 else abs(hash)
    }
}

@LLMDescription("Tools for searching the in-memory knowledge base.")
internal class KnowledgeBaseToolSet(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {

    @Tool("search_knowledge_base")
    @LLMDescription("Search the knowledge base for the most relevant documents. Returns each matching document's ID and text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing the information needed.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        if (count <= 0) return "No relevant documents"

        val results = storage
            .mostRelevantDocuments(query = query, count = count, similarityThreshold = 0.2)
            .toList()

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { document ->
            buildString {
                append("ID: ")
                append(document.id)
                append('\n')
                append("Text: ")
                append(document.text)
            }
        }
    }
}

private suspend fun buildKnowledgeBaseStorage(
    documents: List<KnowledgeDocument>,
): InMemoryDocumentEmbeddingStorage<KnowledgeDocument> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    documents.forEach { document ->
        storage.store(document)
    }
    return storage
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = buildKnowledgeBaseStorage(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(storage).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        systemPrompt = """
            You answer questions using only the supplied knowledge base.
            Use the search_knowledge_base tool whenever the answer depends on stored documents.
            Prefer the retrieved documents over guessing.
            If the tool returns no relevant documents, say you could not find the answer in the knowledge base.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
