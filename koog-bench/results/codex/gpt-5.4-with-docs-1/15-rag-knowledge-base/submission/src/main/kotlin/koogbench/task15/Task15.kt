package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val DEFAULT_MIN_SCORE = 0.18
private const val VECTOR_SIZE = 128

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val knowledgeIndex = InMemoryKnowledgeIndex.build(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(knowledgeIndex))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer questions using the search_knowledge_base tool.
            Search the knowledge base before answering factual questions about policies or product details.
            Base your final answer on the retrieved documents and stay concise.
        """.trimIndent(),
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}

private class KnowledgeBaseTools(
    private val index: InMemoryKnowledgeIndex,
) : ToolSet {

    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for documents relevant to the query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing the information to retrieve.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        if (count <= 0) {
            return "No relevant documents"
        }

        val request = SimilaritySearchRequest(
            queryText = query,
            limit = count,
            minScore = DEFAULT_MIN_SCORE,
        )

        val matches = index.search(request)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { match ->
            buildString {
                append("ID: ")
                append(match.document.id)
                append('\n')
                append("Text: ")
                append(match.document.text)
            }
        }
    }
}

private class InMemoryKnowledgeIndex private constructor(
    private val entries: List<IndexedKnowledgeDocument>,
) {
    fun search(request: SimilaritySearchRequest): List<ScoredKnowledgeDocument> {
        val queryVector = embed(request.queryText)
        if (queryVector.isZero()) {
            return emptyList()
        }

        return entries
            .asSequence()
            .map { entry ->
                ScoredKnowledgeDocument(
                    document = entry.document,
                    score = cosineSimilarity(queryVector, entry.embedding),
                )
            }
            .filter { it.score >= request.minScore }
            .sortedByDescending { it.score }
            .take(request.limit)
            .toList()
    }

    companion object {
        fun build(documents: List<KnowledgeDocument>): InMemoryKnowledgeIndex {
            val entries = documents.map { document ->
                val combinedText = buildString {
                    append(document.id)
                    append(' ')
                    append(document.text)
                }
                IndexedKnowledgeDocument(
                    document = document,
                    embedding = embed(combinedText),
                )
            }
            return InMemoryKnowledgeIndex(entries)
        }
    }
}

private data class IndexedKnowledgeDocument(
    val document: KnowledgeDocument,
    val embedding: DoubleArray,
)

private data class ScoredKnowledgeDocument(
    val document: KnowledgeDocument,
    val score: Double,
)

private fun embed(text: String): DoubleArray {
    val vector = DoubleArray(VECTOR_SIZE)
    val tokens = tokenize(text)
    if (tokens.isEmpty()) {
        return vector
    }

    tokens.forEach { token ->
        val bucket = (token.hashCode() and Int.MAX_VALUE) % VECTOR_SIZE
        vector[bucket] += 1.0
    }

    val norm = sqrt(vector.sumOf { it * it })
    if (norm == 0.0) {
        return vector
    }

    for (i in vector.indices) {
        vector[i] /= norm
    }
    return vector
}

private fun cosineSimilarity(left: DoubleArray, right: DoubleArray): Double {
    var dot = 0.0
    for (i in left.indices) {
        dot += left[i] * right[i]
    }
    return dot
}

private fun DoubleArray.isZero(): Boolean = all { it == 0.0 }

private fun tokenize(text: String): List<String> {
    return TOKEN_PATTERN
        .findAll(text.lowercase())
        .map { normalizeToken(it.value) }
        .filter { it.isNotEmpty() && it !in STOP_WORDS }
        .toList()
}

private fun normalizeToken(token: String): String {
    val canonical = SYNONYMS[token] ?: token
    return when {
        canonical.length > 4 && canonical.endsWith("ies") -> canonical.dropLast(3) + "y"
        canonical.length > 5 && canonical.endsWith("ing") -> canonical.dropLast(3)
        canonical.length > 4 && canonical.endsWith("ed") -> canonical.dropLast(2)
        canonical.length > 4 && canonical.endsWith("es") -> canonical.dropLast(2)
        canonical.length > 3 && canonical.endsWith("s") -> canonical.dropLast(1)
        else -> canonical
    }
}

private val TOKEN_PATTERN = Regex("[a-z0-9]+")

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
    "i",
    "in",
    "is",
    "it",
    "of",
    "on",
    "or",
    "that",
    "the",
    "their",
    "this",
    "to",
    "what",
    "when",
    "where",
    "which",
    "who",
    "why",
    "with",
    "within",
    "your",
)

private val SYNONYMS = mapOf(
    "refunds" to "refund",
    "reimbursement" to "refund",
    "reimbursements" to "refund",
    "policies" to "policy",
    "returns" to "return",
    "cancellations" to "cancellation",
)
