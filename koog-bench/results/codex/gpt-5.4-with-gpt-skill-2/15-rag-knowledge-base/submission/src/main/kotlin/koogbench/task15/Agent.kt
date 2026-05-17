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
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(DeterministicKnowledgeEmbedder())
    storage.add(documents)

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(storage).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        maxIterations = 8,
        systemPrompt = """
            You answer questions using the provided knowledge base tool.
            When the answer depends on the knowledge base, call `search_knowledge_base` first.
            Cite the matching document ids in the final answer and do not invent facts beyond the tool results.
            If the tool reports that no relevant documents were found, say that you do not know based on the knowledge base.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}

private class KnowledgeBaseTools(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {

    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to a query. Returns matching document ids and texts.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search phrase to look up in the knowledge base.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            return "No relevant documents for the provided query."
        }

        val results = storage.search(
            SimilaritySearchRequest(
                queryText = normalizedQuery,
                limit = count.coerceAtLeast(1),
                minScore = MIN_RELEVANCE_SCORE,
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents for query: $normalizedQuery"
        }

        return results.joinToString(separator = "\n\n") { result ->
            "id: ${result.document.id}\ntext: ${result.document.text}"
        }
    }
}

private class DeterministicKnowledgeEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector {
        val buckets = DoubleArray(EMBEDDING_DIMENSIONS)
        val normalized = normalizeText(text)
        val terms = extractTerms(normalized)

        if (terms.isEmpty()) {
            buckets[0] = 1.0
            return Vector(buckets.toList())
        }

        for (term in terms) {
            val index = positiveModulo(term.hashCode(), EMBEDDING_DIMENSIONS)
            buckets[index] += 1.0
        }

        val magnitude = sqrt(buckets.sumOf { it * it })
        if (magnitude == 0.0) {
            buckets[0] = 1.0
            return Vector(buckets.toList())
        }

        return Vector(buckets.map { it / magnitude })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val cosine = embedding1.cosineSimilarity(embedding2)
        return 1.0 - cosine.coerceIn(-1.0, 1.0)
    }

    private fun extractTerms(text: String): List<String> {
        if (text.isBlank()) return emptyList()

        val rawTokens = TOKEN_REGEX.findAll(text).map { it.value }.toList()
        if (rawTokens.isEmpty()) return emptyList()

        val tokens = rawTokens.filterNot { it in STOP_WORDS }
        val contentTokens = if (tokens.isEmpty()) rawTokens else tokens

        val terms = mutableListOf<String>()
        terms += contentTokens.map { "tok:$it" }

        for (i in 0 until contentTokens.lastIndex) {
            terms += "bigram:${contentTokens[i]}_${contentTokens[i + 1]}"
        }

        for (token in contentTokens) {
            if (token.length <= 2) continue
            for (i in 0..token.length - 3) {
                terms += "tri:${token.substring(i, i + 3)}"
            }
        }

        return terms
    }
}

private fun normalizeText(text: String): String {
    return text.lowercase()
        .replace(NON_ALPHANUMERIC_REGEX, " ")
        .replace(MULTISPACE_REGEX, " ")
        .trim()
}

private fun positiveModulo(value: Int, modulus: Int): Int {
    val remainder = value % modulus
    return if (remainder >= 0) remainder else remainder + modulus
}

private const val EMBEDDING_DIMENSIONS = 384
private const val MIN_RELEVANCE_SCORE = 0.22

private val TOKEN_REGEX = Regex("[a-z0-9]+")
private val NON_ALPHANUMERIC_REGEX = Regex("[^a-z0-9]+")
private val MULTISPACE_REGEX = Regex("\\s+")

private val STOP_WORDS = setOf(
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "by",
    "for",
    "from",
    "how",
    "in",
    "is",
    "it",
    "of",
    "on",
    "or",
    "that",
    "the",
    "this",
    "to",
    "was",
    "what",
    "when",
    "where",
    "which",
    "who",
    "why",
    "with",
    "your",
)
