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
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())

    documents.forEach { document ->
        storage.store(document)
    }

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(storage))
    }

    val systemPrompt = """
        You answer questions using only the provided knowledge base.
        Use the search_knowledge_base tool whenever a question needs document lookup.
        Prefer the most relevant document excerpts and do not invent facts.
        If the tool returns no relevant documents, say that you could not find an answer in the knowledge base.
    """.trimIndent()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        toolRegistry = toolRegistry,
        systemPrompt = systemPrompt,
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}

@LLMDescription("Tools for searching the in-memory knowledge base.")
internal class KnowledgeBaseToolSet(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription(
        "Search the knowledge base for documents relevant to a query. " +
            "Returns the matching document IDs and texts, or No relevant documents if nothing matches."
    )
    suspend fun searchKnowledgeBase(
        @LLMDescription("The user question or search phrase.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        val limit = count.coerceAtLeast(1)
        val results = storage
            .rankDocuments(query)
            .take(limit)
            .toList()

        val relevant = results.filter { result -> result.score.value > 0.08 }
        if (relevant.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            relevant.forEachIndexed { index, result ->
                if (index > 0) appendLine()
                appendLine("Document ID: ${result.document.id}")
                appendLine("Text: ${result.document.text}")
            }
        }.trimEnd()
    }
}

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector {
        val buckets = DoubleArray(VECTOR_SIZE)
        val tokens = tokenize(text)
        if (tokens.isEmpty()) {
            return Vector(buckets.toList())
        }

        for (token in tokens) {
            val index = (token.hashCode() and Int.MAX_VALUE) % VECTOR_SIZE
            buckets[index] += 1.0
        }

        val norm = sqrt(buckets.sumOf { it * it }).takeIf { it > 0.0 } ?: 1.0
        return Vector(buckets.map { it / norm })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val size = minOf(embedding1.values.size, embedding2.values.size)
        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0
        for (i in 0 until size) {
            val a = embedding1.values[i]
            val b = embedding2.values[i]
            dot += a * b
            norm1 += a * a
            norm2 += b * b
        }
        if (norm1 == 0.0 || norm2 == 0.0) return 1.0
        val similarity = dot / (sqrt(norm1) * sqrt(norm2))
        return 1.0 - similarity.coerceIn(-1.0, 1.0)
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .split(Regex("\\s+"))
            .map { it.trim() }
            .filter { it.isNotEmpty() && it !in STOP_WORDS }

    private companion object {
        const val VECTOR_SIZE = 256

        val STOP_WORDS = setOf(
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
            "has",
            "have",
            "in",
            "is",
            "it",
            "no",
            "of",
            "on",
            "or",
            "that",
            "the",
            "to",
            "was",
            "were",
            "what",
            "when",
            "where",
            "which",
            "who",
            "why",
            "with",
        )
    }
}
