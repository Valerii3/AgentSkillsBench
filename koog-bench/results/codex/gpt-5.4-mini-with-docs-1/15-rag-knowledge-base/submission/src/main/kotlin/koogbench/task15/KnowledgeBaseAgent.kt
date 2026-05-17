package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.SearchStorage
import ai.koog.rag.base.storage.WriteStorage
import ai.koog.rag.base.storage.search.SearchResult
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import java.lang.reflect.Constructor
import java.util.LinkedHashMap
import java.util.Locale
import kotlin.math.max

data class KnowledgeDocument(val id: String, val text: String)

private const val SEARCH_TOOL_NAME = "search_knowledge_base"

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = KnowledgeBaseStorage(documents)
    val tools = ToolRegistry {
        tools(KnowledgeBaseTools(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = buildSystemPrompt(),
        toolRegistry = tools,
    ) {
        installExtraFeatures()
    }
}

private fun buildSystemPrompt(): String = """
    You answer questions using the provided knowledge base.
    When the question may depend on stored knowledge, call the search_knowledge_base tool.
    Use only the returned documents as evidence, and answer concisely.
""".trimIndent()

private class KnowledgeBaseTools(
    private val storage: KnowledgeBaseStorage,
) : ToolSet {
    @Tool(customName = SEARCH_TOOL_NAME)
    @LLMDescription("Search the in-memory knowledge base for documents relevant to a query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing what information is needed.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val results = storage.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = max(0, count),
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { result ->
            "${result.document.id}: ${result.document.text}"
        }
    }
}

private class KnowledgeBaseStorage(
    documents: List<KnowledgeDocument>,
) : SearchStorage<KnowledgeDocument, SimilaritySearchRequest>,
    WriteStorage<KnowledgeDocument> {

    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val tokens: Set<String>,
    )

    private val documentsById = LinkedHashMap<String, IndexedDocument>()

    init {
        addBlocking(documents)
    }

    override suspend fun add(
        records: List<KnowledgeDocument>,
        namespace: String?,
    ): List<String> = addBlocking(records)

    override suspend fun search(
        request: SimilaritySearchRequest,
        namespace: String?,
    ): List<SearchResult<KnowledgeDocument>> {
        val queryTokens = tokenize(request.queryText)
        if (queryTokens.isEmpty()) return emptyList()

        val ranked = documentsById.values.map { indexed ->
            indexed.document to jaccard(queryTokens, indexed.tokens)
        }
            .filter { (_, score) -> score > request.minScore }
            .sortedWith(
                compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }
                    .thenBy { it.first.id }
            )
            .take(request.limit)

        return ranked.map { (document, score) ->
            createSearchResult(document, score)
        }
    }

    private fun addBlocking(records: List<KnowledgeDocument>): List<String> {
        records.forEach { record ->
            documentsById[record.id] = IndexedDocument(
                document = record,
                tokens = tokenize(record.id) + tokenize(record.text),
            )
        }
        return records.map { it.id }
    }

    private fun tokenize(text: String): Set<String> =
        text.lowercase(Locale.ROOT)
            .split(TokenPattern)
            .asSequence()
            .map { normalizeToken(it) }
            .filter { it.isNotBlank() }
            .toSet()

    private fun normalizeToken(token: String): String {
        val trimmed = token.trim()
        return when {
            trimmed.length <= 3 -> trimmed
            trimmed.endsWith("s") && !trimmed.endsWith("ss") -> trimmed.dropLast(1)
            else -> trimmed
        }
    }

    private fun jaccard(left: Set<String>, right: Set<String>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val intersection = left.intersect(right).size.toDouble()
        val union = left.union(right).size.toDouble()
        return if (union == 0.0) 0.0 else intersection / union
    }

    @Suppress("UNCHECKED_CAST")
    private fun createSearchResult(
        document: KnowledgeDocument,
        score: Double,
    ): SearchResult<KnowledgeDocument> {
        val ctor = SearchResult::class.java.constructors.firstSearchResultConstructor()
        val scoreValue = instantiateScore(ctor.parameterTypes[1], score)
        return ctor.newInstance(document, scoreValue) as SearchResult<KnowledgeDocument>
    }

    private fun Array<Constructor<*>>.firstSearchResultConstructor(): Constructor<*> =
        firstOrNull { it.parameterCount == 2 }
            ?: error("Unsupported SearchResult constructor shape")

    private fun instantiateScore(scoreType: Class<*>, score: Double): Any {
        if (scoreType == java.lang.Double.TYPE || scoreType == java.lang.Double::class.java) {
            return score
        }

        scoreType.constructors.firstOrNull { ctor ->
            ctor.parameterCount == 1 &&
                (ctor.parameterTypes[0] == java.lang.Double.TYPE || ctor.parameterTypes[0] == java.lang.Double::class.java)
        }?.let { ctor ->
            return ctor.newInstance(score)
        }

        error("Unsupported SearchResult score type: ${scoreType.name}")
    }

    private companion object {
        val TokenPattern = Regex("[^\\p{L}\\p{Nd}]+")
    }
}
