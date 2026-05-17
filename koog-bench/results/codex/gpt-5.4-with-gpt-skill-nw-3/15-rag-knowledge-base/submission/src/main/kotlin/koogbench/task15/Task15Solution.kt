package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.longtermmemory.model.MemoryRecord
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.TextDocument
import ai.koog.rag.base.storage.search.SearchResult
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val EMBEDDING_DIMENSIONS = 256
private const val MIN_RELEVANCE_SCORE = 0.0
private const val DEFAULT_NAMESPACE: String? = null

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val searchIndex = KnowledgeBaseIndex.create(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(searchIndex))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag-knowledge-base") {
            system(
                """
                    You answer questions using the knowledge base tool when the user asks about policies, product details, or company facts.
                    Always call `search_knowledge_base` before answering knowledge questions.
                    Base your final answer on the tool results and do not invent missing facts.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private class KnowledgeBaseIndex(
    documents: List<KnowledgeDocument>,
) {
    private val storage = InMemoryDocumentEmbeddingStorage<TextDocument>(DeterministicTextDocumentEmbedder())

    init {
        require(documents.none { it.id.isBlank() }) { "Knowledge document ids must not be blank." }
    }

    suspend fun initialize(documents: List<KnowledgeDocument>) {
        val records = documents.map { document ->
            MemoryRecord(
                content = document.text,
                id = document.id,
                metadata = mapOf("documentId" to document.id),
            )
        }
        storage.add(records, DEFAULT_NAMESPACE)
    }

    suspend fun search(query: String, count: Int): List<SearchResult<TextDocument>> {
        if (query.isBlank() || count <= 0) {
            return emptyList()
        }

        val queryTokens = tokenize(query)

        return storage.search(
            request = SimilaritySearchRequest(
                queryText = query,
                limit = count.coerceIn(1, 20),
                minScore = MIN_RELEVANCE_SCORE,
            ),
            namespace = DEFAULT_NAMESPACE,
        )
            .filter { result ->
                queryTokens.isEmpty() || tokenize("${result.document.id.orEmpty()} ${result.document.content}")
                    .intersect(queryTokens)
                    .isNotEmpty()
            }
    }

    companion object {
        suspend fun create(documents: List<KnowledgeDocument>): KnowledgeBaseIndex =
            KnowledgeBaseIndex(documents).also { it.initialize(documents) }
    }
}

@LLMDescription("Tools for searching the in-memory knowledge base.")
private class KnowledgeBaseTools(
    private val index: KnowledgeBaseIndex,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to the given query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The natural-language query to search for.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        val results = index.search(query = query, count = count)
        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { result ->
            val id = result.document.id ?: "unknown"
            buildString {
                append("Document ID: ")
                append(id)
                append('\n')
                append("Text: ")
                append(result.document.content)
            }
        }
    }
}

private class DeterministicTextDocumentEmbedder : DocumentEmbedder<TextDocument> {
    override suspend fun embed(text: String): Vector = embedNormalized(normalize(text))

    override suspend fun embed(document: TextDocument): Vector {
        val content = buildString {
            append(document.id.orEmpty().replace('-', ' '))
            append(' ')
            append(document.content)
        }
        return embed(content)
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double =
        1.0 - embedding1.values.zip(embedding2.values).sumOf { (left, right) -> left * right }

    private fun embedNormalized(normalizedText: String): Vector {
        val values = DoubleArray(EMBEDDING_DIMENSIONS)

        normalizedText
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .forEach { token ->
                val hash = token.hashCode()
                val index = (hash and Int.MAX_VALUE) % EMBEDDING_DIMENSIONS
                val sign = if ((hash and 1) == 0) 1.0 else -1.0
                val weight = 1.0 + (token.length.coerceAtMost(12) / 12.0)
                values[index] += sign * weight
            }

        val magnitude = sqrt(values.sumOf { it * it })
        if (magnitude == 0.0) {
            return Vector(List(EMBEDDING_DIMENSIONS) { 0.0 })
        }

        return Vector(values.map { it / magnitude })
    }

    private fun normalize(text: String): String =
        text
            .lowercase()
            .replace(Regex("[^a-z0-9\\s-]"), " ")
            .replace('-', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
}

private fun tokenize(text: String): Set<String> =
    text
        .lowercase()
        .replace(Regex("[^a-z0-9\\s-]"), " ")
        .replace('-', ' ')
        .split(Regex("\\s+"))
        .filter { it.length >= 3 }
        .toSet()
