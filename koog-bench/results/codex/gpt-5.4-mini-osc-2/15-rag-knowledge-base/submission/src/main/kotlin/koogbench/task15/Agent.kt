package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector {
        val buckets = DoubleArray(DIMENSION)
        val tokens = tokenize(text)
        if (tokens.isEmpty()) {
            return Vector(buckets.toList())
        }

        for (token in tokens) {
            buckets[indexFor(token)] += 1.0
        }

        for (i in 0 until tokens.lastIndex) {
            buckets[indexFor(tokens[i] + " " + tokens[i + 1], salt = 1)] += 2.0
        }

        return Vector(buckets.toList())
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val values1 = embedding1.values
        val values2 = embedding2.values
        val length = minOf(values1.size, values2.size)
        var dot = 0.0
        var norm1 = 0.0
        var norm2 = 0.0

        for (i in 0 until length) {
            val a = values1[i]
            val b = values2[i]
            dot += a * b
            norm1 += a * a
            norm2 += b * b
        }

        if (norm1 == 0.0 || norm2 == 0.0) {
            return 1.0
        }

        val similarity = dot / (sqrt(norm1) * sqrt(norm2))
        return 1.0 - similarity.coerceIn(-1.0, 1.0)
    }

    private fun tokenize(text: String): List<String> =
        TOKEN_REGEX.findAll(text.lowercase())
            .map { it.value }
            .filterNot { it.length <= 1 && it.all(Char::isDigit).not() }
            .filterNot { it in STOP_WORDS }
            .toList()

    private fun indexFor(token: String, salt: Int = 0): Int {
        val mixed = token.hashCode() * 31 + salt * 17
        return ((mixed % DIMENSION) + DIMENSION) % DIMENSION
    }

    private companion object {
        const val DIMENSION = 1024
        val TOKEN_REGEX = Regex("[a-z0-9]+")
        val STOP_WORDS = setOf(
            "a", "an", "and", "are", "as", "at", "be", "but", "by", "for", "from",
            "has", "have", "how", "i", "in", "is", "it", "its", "of", "on", "or",
            "our", "the", "their", "there", "this", "to", "was", "we", "what", "when",
            "where", "which", "who", "why", "with", "you", "your"
        )
    }
}

class KnowledgeBaseToolSet(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : ToolSet {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for documents relevant to a query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search phrase to match against the corpus.")
        query: String,
        @LLMDescription("The maximum number of matching documents to return.")
        count: Int,
    ): String {
        val relevantDocuments = storage.mostRelevantDocuments(
            query = query,
            count = count.coerceAtLeast(0),
            similarityThreshold = 0.15,
        ).toList()

        if (relevantDocuments.isEmpty()) {
            return "No relevant documents"
        }

        return relevantDocuments.joinToString(separator = "\n\n") { document ->
            "id=${document.id}\ntext=${document.text}"
        }
    }
}

private suspend fun buildKnowledgeStorage(
    documents: List<KnowledgeDocument>,
): InMemoryDocumentEmbeddingStorage<KnowledgeDocument> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    for (document in documents) {
        storage.store(document)
    }
    return storage
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = buildKnowledgeStorage(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(storage).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = buildString {
            appendLine("You answer questions using only the knowledge base.")
            appendLine("If you need information, call search_knowledge_base.")
            appendLine("Use the returned document ids when citing sources.")
        },
        toolRegistry = toolRegistry,
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
