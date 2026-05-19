package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val EMBEDDING_DIMENSION = 256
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
    "had",
    "has",
    "have",
    "he",
    "her",
    "his",
    "i",
    "in",
    "is",
    "it",
    "its",
    "me",
    "of",
    "on",
    "or",
    "our",
    "she",
    "that",
    "the",
    "their",
    "them",
    "there",
    "they",
    "this",
    "to",
    "was",
    "we",
    "were",
    "what",
    "when",
    "where",
    "which",
    "who",
    "why",
    "with",
    "you",
    "your",
)

private fun normalizeToken(raw: String): String? {
    var token = raw.lowercase()
    if (token.isBlank() || token in STOP_WORDS) return null

    token = when {
        token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
        token.length > 4 && token.endsWith("ing") -> token.dropLast(3)
        token.length > 3 && token.endsWith("ed") -> token.dropLast(2)
        token.length > 3 && token.endsWith("s") && !token.endsWith("ss") && !token.endsWith("us") -> token.dropLast(1)
        else -> token
    }

    return token.takeIf { it.isNotBlank() && it !in STOP_WORDS }
}

private fun tokenize(text: String): List<String> =
    Regex("[A-Za-z0-9]+")
        .findAll(text)
        .mapNotNull { match -> normalizeToken(match.value) }
        .toList()

private fun hashedVector(text: String): Vector {
    val counts = DoubleArray(EMBEDDING_DIMENSION)
    val tokens = tokenize(text)
    if (tokens.isEmpty()) {
        return Vector(List(EMBEDDING_DIMENSION) { 0.0 })
    }

    for (token in tokens) {
        val index = token.hashCode().floorMod(EMBEDDING_DIMENSION)
        counts[index] += 1.0
    }

    var squaredSum = 0.0
    for (value in counts) {
        squaredSum += value * value
    }
    val norm = sqrt(squaredSum)
    if (norm == 0.0) {
        return Vector(List(EMBEDDING_DIMENSION) { 0.0 })
    }

    return Vector(counts.map { it / norm })
}

private fun Int.floorMod(modulus: Int): Int = ((this % modulus) + modulus) % modulus

private object KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument>, Embedder {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector = hashedVector(text)

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val left = embedding1.values
        val right = embedding2.values
        val size = minOf(left.size, right.size)
        if (size == 0) return 1.0

        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in 0 until size) {
            val l = left[index]
            val r = right[index]
            dot += l * r
            leftNorm += l * l
            rightNorm += r * r
        }

        if (leftNorm == 0.0 || rightNorm == 0.0) return 1.0

        val similarity = dot / (sqrt(leftNorm) * sqrt(rightNorm))
        return 1.0 - similarity.coerceIn(-1.0, 1.0)
    }
}

@LLMDescription("Searches a knowledge base of embedded documents and returns the most relevant matches.")
class KnowledgeBaseTools(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to the query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The user question or search text.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val limit = count.coerceAtLeast(0)
        if (limit == 0) return "No relevant documents"

        val matches = storage.mostRelevantDocuments(
            query = query,
            count = limit,
            similarityThreshold = 0.01,
        ).toList()

        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n") { document ->
            "${document.id}: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder)
    for (document in documents) {
        storage.store(document)
    }

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer questions using only the provided knowledge base.
            Always use the search_knowledge_base tool before answering.
            If the tool returns no relevant documents, say you could not find supporting information in the knowledge base.
        """.trimIndent(),
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
