package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val NO_RELEVANT_DOCUMENTS = "No relevant documents"

private const val SYSTEM_PROMPT = """
You answer questions using only the supplied knowledge base.
For factual questions, call the search_knowledge_base tool before answering.
Use a focused search query distilled from the user's request and a small count such as 3.
If the tool reports no relevant documents, say that the knowledge base does not contain a relevant answer.
When documents are returned, answer strictly from those documents.
"""

@Volatile
private var activeKnowledgeBase: RagKnowledgeBase = RagKnowledgeBase(emptyList())

fun search_knowledge_base(query: String, count: Int): String =
    activeKnowledgeBase.search(query = query, count = count)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    activeKnowledgeBase = RagKnowledgeBase(documents)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = SYSTEM_PROMPT.trimIndent(),
        strategy = chatAgentStrategy(),
        toolRegistry = ToolRegistry {
            tool(::search_knowledge_base)
        },
    ) {
        @Suppress("UNCHECKED_CAST")
        (this as? GraphAIAgent.FeatureContext)?.installExtraFeatures()
    }
}

private class RagKnowledgeBase(documents: List<KnowledgeDocument>) {
    private val store = InMemoryDocumentStore(documents)
    private val embedder = DeterministicEmbedder()
    private val index = SimilaritySearchIndex(
        embeddings = store.documents.map { document ->
            DocumentEmbedding(
                id = document.id,
                text = document.text,
                vector = embedder.embed(document.text),
            )
        },
    )

    fun search(query: String, count: Int): String {
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            return NO_RELEVANT_DOCUMENTS
        }

        val queryVector = embedder.embed(normalizedQuery)
        val matches = index.search(queryVector = queryVector, queryText = normalizedQuery, count = count)
        if (matches.isEmpty()) {
            return NO_RELEVANT_DOCUMENTS
        }

        return matches.joinToString(separator = "\n\n") { match ->
            buildString {
                append("Document ID: ")
                append(match.id)
                append('\n')
                append("Text: ")
                append(match.text)
            }
        }
    }
}

private class InMemoryDocumentStore(documents: List<KnowledgeDocument>) {
    val documents: List<StoredDocument> = documents.map { StoredDocument(id = it.id, text = it.text) }
}

private data class StoredDocument(
    val id: String,
    val text: String,
)

private data class DocumentEmbedding(
    val id: String,
    val text: String,
    val vector: SparseVector,
)

private class SimilaritySearchIndex(
    private val embeddings: List<DocumentEmbedding>,
) {
    fun search(queryVector: SparseVector, queryText: String, count: Int): List<DocumentEmbedding> {
        val limit = count.coerceAtLeast(1)
        val queryTokens = tokenize(queryText)

        return embeddings
            .asSequence()
            .map { candidate ->
                val cosine = cosineSimilarity(queryVector, candidate.vector)
                val lexicalBoost = lexicalBoost(queryTokens = queryTokens, documentText = candidate.text)
                candidate to (cosine + lexicalBoost)
            }
            .filter { (_, score) -> score >= 0.12 }
            .sortedByDescending { (_, score) -> score }
            .map { (candidate, _) -> candidate }
            .take(limit)
            .toList()
    }

    private fun lexicalBoost(queryTokens: Set<String>, documentText: String): Double {
        if (queryTokens.isEmpty()) {
            return 0.0
        }

        val documentTokens = tokenize(documentText)
        if (documentTokens.isEmpty()) {
            return 0.0
        }

        val overlapCount = queryTokens.count(documentTokens::contains)
        if (overlapCount == 0) {
            return 0.0
        }

        return overlapCount.toDouble() / queryTokens.size * 0.5
    }
}

private class DeterministicEmbedder {
    fun embed(text: String): SparseVector {
        val features = linkedMapOf<String, Double>()

        for (token in tokenize(text)) {
            features[token] = (features[token] ?: 0.0) + 1.0
        }

        val compact = text.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .replace(Regex("\\s+"), " ")

        if (compact.isNotEmpty()) {
            val padded = "  $compact  "
            for (index in 0..padded.length - 3) {
                val trigram = padded.substring(index, index + 3)
                features["tri:$trigram"] = (features["tri:$trigram"] ?: 0.0) + 0.15
            }
        }

        return SparseVector(features = features.toMap())
    }
}

private data class SparseVector(
    val features: Map<String, Double>,
) {
    val norm: Double = sqrt(features.values.sumOf { value -> value * value })
}

private fun cosineSimilarity(left: SparseVector, right: SparseVector): Double {
    if (left.norm == 0.0 || right.norm == 0.0) {
        return 0.0
    }

    val smaller = if (left.features.size <= right.features.size) left.features else right.features
    val larger = if (smaller === left.features) right.features else left.features
    val dotProduct = smaller.entries.sumOf { (feature, value) -> value * (larger[feature] ?: 0.0) }
    return dotProduct / (left.norm * right.norm)
}

private fun tokenize(text: String): Set<String> =
    Regex("[a-z0-9]+")
        .findAll(text.lowercase())
        .map { it.value }
        .filter { it.length > 1 }
        .toSet()
