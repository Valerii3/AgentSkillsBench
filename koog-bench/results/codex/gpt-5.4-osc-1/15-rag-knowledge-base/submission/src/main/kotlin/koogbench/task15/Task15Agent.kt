package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.backend.InMemoryVectorStorageBackend
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.EmbeddingStorage
import kotlin.math.max
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val VECTOR_DIMENSIONS = 256
private const val SEARCH_MIN_SCORE = 0.18

private class DeterministicKnowledgeEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(text: String): Vector = embedTokens(extractFeatures(text))

    override suspend fun embed(document: KnowledgeDocument): Vector =
        embedTokens(extractFeatures(document.text))

    override fun diff(embedding1: Vector, embedding2: Vector): Double =
        1.0 - embedding1.cosineSimilarity(embedding2)

    private fun embedTokens(features: List<String>): Vector {
        if (features.isEmpty()) {
            return Vector(List(VECTOR_DIMENSIONS) { 0.0 })
        }

        val values = DoubleArray(VECTOR_DIMENSIONS)
        for (feature in features) {
            val hash = stableHash(feature)
            val index = ((hash.toLong() and 0x7FFF_FFFFL) % VECTOR_DIMENSIONS).toInt()
            val sign = if ((hash and 1) == 0) 1.0 else -1.0
            values[index] += sign
        }

        val norm = sqrt(values.sumOf { it * it })
        if (norm == 0.0) {
            return Vector(List(VECTOR_DIMENSIONS) { 0.0 })
        }

        return Vector(values.map { it / norm })
    }

    private fun extractFeatures(text: String): List<String> {
        val tokens = text
            .lowercase()
            .split(NON_WORD_REGEX)
            .asSequence()
            .map(::normalizeToken)
            .filter { it.isNotEmpty() && it !in STOP_WORDS }
            .toList()

        if (tokens.isEmpty()) {
            return emptyList()
        }

        val features = ArrayList<String>(tokens.size * 2)
        features += tokens
        for (index in 0 until tokens.lastIndex) {
            features += "${tokens[index]}_${tokens[index + 1]}"
        }
        return features
    }

    private fun normalizeToken(token: String): String {
        if (token.length <= 2) return token
        return when {
            token.endsWith("ies") && token.length > 4 -> token.dropLast(3) + "y"
            token.endsWith("ing") && token.length > 5 -> token.dropLast(3)
            token.endsWith("ed") && token.length > 4 -> token.dropLast(2)
            token.endsWith("es") && token.length > 4 -> token.dropLast(2)
            token.endsWith("s") && token.length > 3 -> token.dropLast(1)
            else -> token
        }
    }

    private fun stableHash(value: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (char in value) {
            hash = hash xor char.code
            hash *= 0x01000193
        }
        return hash
    }

    private companion object {
        val NON_WORD_REGEX = Regex("[^a-z0-9]+")

        val STOP_WORDS = setOf(
            "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "how",
            "i", "in", "is", "it", "my", "of", "on", "or", "our", "that", "the",
            "their", "this", "to", "we", "what", "when", "where", "which", "who",
            "will", "with", "you", "your"
        )
    }
}

class KnowledgeBaseToolSet(
    private val storage: EmbeddingStorage<KnowledgeDocument>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription(
        "Search the knowledge base for documents relevant to the user's question. " +
            "Returns matching document IDs and full document text."
    )
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing the information to retrieve.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val results = storage.search(
            request = SimilaritySearchRequest(
                queryText = query,
                limit = max(count, 1),
                minScore = SEARCH_MIN_SCORE,
            ),
            namespace = null,
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            results.forEachIndexed { index, result ->
                if (index > 0) append("\n\n")
                append("ID: ")
                append(result.document.id)
                append('\n')
                append("Text: ")
                append(result.document.text)
            }
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = EmbeddingStorage(
        embedder = DeterministicKnowledgeEmbedder(),
        storage = InMemoryVectorStorageBackend(),
    )
    storage.add(documents, namespace = null)

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(storage))
    }

    return ai.koog.agents.core.agent.AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer questions using the provided knowledge base.
            For factual questions, call the search_knowledge_base tool before answering.
            Base your answer on the retrieved documents.
            If the tool returns "No relevant documents", say that no relevant knowledge base documents were found.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 6,
        installFeatures = installExtraFeatures,
    )
}
