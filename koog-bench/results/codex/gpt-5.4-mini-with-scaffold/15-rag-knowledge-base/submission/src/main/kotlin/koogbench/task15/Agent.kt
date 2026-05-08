package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val stopWords = setOf(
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
    "how",
    "i",
    "in",
    "is",
    "it",
    "of",
    "on",
    "or",
    "our",
    "that",
    "the",
    "this",
    "to",
    "was",
    "we",
    "what",
    "when",
    "where",
    "which",
    "who",
    "why",
    "with",
    "you",
)

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    private val dimension = 256

    override suspend fun embed(document: KnowledgeDocument): Vector = embed("${document.id} ${document.text}")

    override suspend fun embed(text: String): Vector {
        val values = DoubleArray(dimension)
        for (token in tokenize(text)) {
            values[Math.floorMod(token.hashCode(), dimension)] += 1.0
        }

        val norm = sqrt(values.sumOf { it * it })
        if (norm == 0.0) {
            return Vector(List(dimension) { 0.0 })
        }

        return Vector(values.map { it / norm })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val values1 = embedding1.values
        val values2 = embedding2.values
        val size = minOf(values1.size, values2.size)
        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0

        for (index in 0 until size) {
            val v1 = values1[index]
            val v2 = values2[index]
            dot += v1 * v2
            norm1 += v1 * v1
            norm2 += v2 * v2
        }

        val denominator = sqrt(norm1) * sqrt(norm2)
        if (denominator == 0.0) {
            return 1.0
        }
        val cosineSimilarity = (dot / denominator).coerceIn(-1.0, 1.0)
        return 1.0 - cosineSimilarity
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .map(String::trim)
            .filter(String::isNotEmpty)
            .map(::normalizeToken)
            .filter { it.isNotEmpty() && it !in stopWords }
            .toList()

    private fun normalizeToken(token: String): String {
        if (token.any(Char::isDigit)) {
            return token
        }
        return when {
            token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
            token.length > 4 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 3 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 3 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") -> token.dropLast(1)
            else -> token
        }
    }
}

@LLMDescription("Knowledge base search tools")
private class KnowledgeBaseToolSet(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for the most relevant documents.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("Search query")
        query: String,
        @LLMDescription("Maximum number of documents to return")
        count: Int,
    ): String {
        val limit = count.coerceAtLeast(0)
        val relevantDocuments = storage.mostRelevantDocuments(
            query = query,
            count = limit,
            similarityThreshold = 0.10,
        ).toList()

        if (relevantDocuments.isEmpty()) {
            return "No relevant documents"
        }

        return relevantDocuments.joinToString(separator = "\n\n") { document ->
            "Document ID: ${document.id}\nText: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    for (document in documents) {
        storage.store(document)
    }

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(storage).asTools())
    }

    @Suppress("UNCHECKED_CAST")
    val featureInstaller = installExtraFeatures as AIAgent.FeatureContext.() -> Unit

    return AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        systemPrompt = "You answer questions using the search_knowledge_base tool and only the supplied knowledge base.",
        temperature = 0.0,
        toolRegistry = toolRegistry,
        maxIterations = 8,
        installFeatures = featureInstaller,
    )
}
