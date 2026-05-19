package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.TextDocument
import ai.koog.rag.base.storage.search.SearchResult
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.backend.InMemoryVectorStorageBackend
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.EmbeddingStorage
import kotlin.math.ln
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

data class IndexedKnowledgeDocument(
    override val id: String,
    override val content: String,
    override val metadata: Map<String, Any> = emptyMap(),
) : TextDocument

private class DeterministicKnowledgeEmbedder(
    documents: List<KnowledgeDocument>,
) : DocumentEmbedder<IndexedKnowledgeDocument> {
    private val synonymMap = mapOf(
        "refunds" to "refund",
        "refunded" to "refund",
        "return" to "refund",
        "returns" to "refund",
        "cancellation" to "cancel",
        "cancellations" to "cancel",
        "shipping" to "ship",
        "deliveries" to "delivery",
    )

    private val vocabulary: Map<String, Int>
    private val inverseDocumentFrequency: DoubleArray

    init {
        val documentCount = documents.size.coerceAtLeast(1)
        val docFrequencies = linkedMapOf<String, Int>()

        documents
            .map { tokenize(indexableText(it.id, it.text)).toSet() }
            .forEach { uniqueTokens ->
                uniqueTokens.forEach { token ->
                    docFrequencies[token] = (docFrequencies[token] ?: 0) + 1
                }
            }

        vocabulary = docFrequencies.keys.withIndex().associate { (index, token) -> token to index }
        inverseDocumentFrequency = DoubleArray(vocabulary.size)

        vocabulary.forEach { (token, index) ->
            val df = docFrequencies.getValue(token)
            inverseDocumentFrequency[index] = ln((documentCount + 1.0) / (df + 1.0)) + 1.0
        }
    }

    override suspend fun embed(document: IndexedKnowledgeDocument): Vector =
        embed(indexableText(document.id, document.content))

    override suspend fun embed(text: String): Vector {
        if (vocabulary.isEmpty()) {
            return Vector(emptyList())
        }

        val counts = DoubleArray(vocabulary.size)
        for (token in tokenize(text)) {
            val index = vocabulary[token] ?: continue
            counts[index] += 1.0
        }

        for (index in counts.indices) {
            counts[index] *= inverseDocumentFrequency[index]
        }

        return Vector(counts.asList())
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val values1 = embedding1.values
        val values2 = embedding2.values
        val size = minOf(values1.size, values2.size)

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

        if (norm1 == 0.0 || norm2 == 0.0) {
            return 0.0
        }

        return dot / (sqrt(norm1) * sqrt(norm2))
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .map(::normalizeToken)
            .filter { it.length > 1 || it.all(Char::isDigit) }

    private fun normalizeToken(token: String): String {
        val remapped = synonymMap[token] ?: token
        return when {
            remapped.endsWith("ies") && remapped.length > 4 -> remapped.dropLast(3) + "y"
            remapped.endsWith("ing") && remapped.length > 5 -> remapped.dropLast(3)
            remapped.endsWith("ed") && remapped.length > 4 -> remapped.dropLast(2)
            remapped.endsWith("es") && remapped.length > 4 -> remapped.dropLast(2)
            remapped.endsWith("s") && remapped.length > 3 -> remapped.dropLast(1)
            else -> remapped
        }
    }
}

class KnowledgeBaseTools(
    private val storage: EmbeddingStorage<IndexedKnowledgeDocument>,
    private val maxDocuments: Int,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription(
        "Search the in-memory knowledge base for documents relevant to the query and return matching document IDs and texts.",
    )
    suspend fun searchKnowledgeBase(
        @LLMDescription("The knowledge-base question or search query.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        val requestedCount = count.coerceIn(1, maxDocuments.coerceAtLeast(1))
        val results = storage.search(
            request = SimilaritySearchRequest(
                queryText = query,
                limit = requestedCount,
                minScore = 0.18,
            ),
        )

        val relevantResults = results.filter { it.score.value >= 0.18 }
        if (relevantResults.isEmpty()) {
            return "No relevant documents"
        }

        return relevantResults.joinToString(separator = "\n\n") { result ->
            formatResult(result)
        }
    }

    private fun formatResult(result: SearchResult<IndexedKnowledgeDocument>): String =
        buildString {
            append("ID: ")
            append(result.document.id)
            append('\n')
            append("Text: ")
            append(result.document.content)
        }
}

private fun indexableText(id: String, text: String): String = "${id.replace('-', ' ')} $text"

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val indexedDocuments = documents.map { document ->
        IndexedKnowledgeDocument(
            id = document.id,
            content = document.text,
        )
    }

    val storage = EmbeddingStorage(
        embedder = DeterministicKnowledgeEmbedder(documents),
        storage = InMemoryVectorStorageBackend(),
    )
    storage.add(indexedDocuments)

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(storage, documents.size))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt =
            """
            You answer questions using the provided knowledge base.
            Use the search_knowledge_base tool whenever a user asks about facts in the knowledge base.
            Base your answer on the tool output and do not invent unsupported details.
            If the tool reports no relevant documents, say that the knowledge base does not contain the answer.
            """.trimIndent(),
        maxIterations = 8,
        installFeatures = installExtraFeatures,
    )
}
