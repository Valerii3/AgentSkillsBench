package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistryBuilder
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.storage.InMemoryTextDocumentEmbeddingStorage
import kotlin.math.max

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = buildKnowledgeStorage(documents)
    val tools = KnowledgeBaseTools(storage)
    val toolRegistry = ToolRegistryBuilder()
        .tool(
            KnowledgeBaseTools::searchKnowledgeBase,
            thisRef = tools,
            name = "search_knowledge_base",
            description = "Search the in-memory knowledge base for relevant documents and return their ids and text."
        )
        .build()

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You answer questions only with help from the search_knowledge_base tool.
            Search before answering questions about the knowledge base.
            Cite the document ids you used in the final answer.
            If the tool says "No relevant documents", say that you do not know from the knowledge base.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private suspend fun buildKnowledgeStorage(
    documents: List<KnowledgeDocument>
): InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String> {
    val embedder = OfflineKeywordEmbedder()
    val provider = object : DocumentProvider<String, KnowledgeDocument> {
        private val documentsById = documents.associateBy { it.id }

        override suspend fun document(path: String): KnowledgeDocument? = documentsById[path]

        override suspend fun text(document: KnowledgeDocument): CharSequence = document.text
    }

    return InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>(
        embedder = embedder,
        documentReader = provider,
    ).also { storage ->
        storage.add(documents)
    }
}

private class KnowledgeBaseTools(
    private val storage: InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>
) {
    @LLMDescription("Search the knowledge base for relevant documents.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The phrase or question to match against the corpus.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val limit = max(count, 1)
        val results = storage.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = limit,
                minScore = MIN_RELEVANCE_SCORE,
            )
        )

        if (results.isEmpty()) {
            return NO_RELEVANT_DOCUMENTS
        }

        return results.joinToString(separator = "\n\n") { result ->
            "id: ${result.document.id}\ntext: ${result.document.text}"
        }
    }

    private companion object {
        private const val MIN_RELEVANCE_SCORE = 0.2
        private const val NO_RELEVANT_DOCUMENTS = "No relevant documents"
    }
}

private class OfflineKeywordEmbedder(
    private val dimensions: Int = 768
) : Embedder {
    override suspend fun embed(text: String): Vector {
        val normalizedTokens = tokenize(text)
        val features = LinkedHashMap<Int, Double>()

        for (token in normalizedTokens) {
            addFeature(features, "tok:$token", 3.0)
        }

        for ((first, second) in normalizedTokens.zipWithNext()) {
            addFeature(features, "bigram:$first|$second", 4.0)
        }

        val normalizedText = normalizedTokens.joinToString(" ")
        for (gram in characterNGrams(normalizedText, n = 3)) {
            addFeature(features, "tri:$gram", 1.0)
        }

        return Vector(
            List(dimensions) { index -> features[index] ?: 0.0 }
        )
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        return 1.0 - embedding1.cosineSimilarity(embedding2)
    }

    private fun addFeature(
        features: MutableMap<Int, Double>,
        feature: String,
        weight: Double,
    ) {
        val slot = (feature.hashCode() and Int.MAX_VALUE) % dimensions
        features[slot] = (features[slot] ?: 0.0) + weight
    }

    private fun tokenize(text: String): List<String> {
        val cleaned = buildString(text.length) {
            for (char in text.lowercase()) {
                append(
                    when {
                        char.isLetterOrDigit() -> char
                        else -> ' '
                    }
                )
            }
        }

        return cleaned
            .split(WHITESPACE)
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { stem(it) }
            .filter { it.isNotEmpty() && it !in STOP_WORDS }
            .toList()
    }

    private fun stem(token: String): String {
        return when {
            token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
            token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 3 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") -> token.dropLast(1)
            else -> token
        }
    }

    private fun characterNGrams(text: String, n: Int): List<String> {
        if (text.length < n) return emptyList()

        val grams = ArrayList<String>(text.length - n + 1)
        for (start in 0..text.length - n) {
            grams += text.substring(start, start + n)
        }
        return grams
    }

    private companion object {
        private val WHITESPACE = "\\s+".toRegex()

        private val STOP_WORDS = setOf(
            "a",
            "an",
            "and",
            "are",
            "as",
            "at",
            "be",
            "by",
            "do",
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
            "that",
            "the",
            "their",
            "there",
            "they",
            "this",
            "to",
            "what",
            "when",
            "where",
            "which",
            "who",
            "with",
            "you",
            "your",
        )
    }
}
