package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import kotlin.math.max

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = DeterministicKnowledgeIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(index))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag") {
            system(
                """
                You answer questions using only the provided knowledge base.
                Use the search_knowledge_base tool to look up relevant documents before answering factual questions.
                Base your final answer on the tool results.
                If the tool reports no relevant documents, say that no relevant documents were found.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}

private class KnowledgeBaseTools(
    private val index: DeterministicKnowledgeIndex,
) : ToolSet {

    @Tool(customName = "search_knowledge_base")
    @LLMDescription(
        "Search the in-memory knowledge base for documents relevant to a query. " +
            "Returns matching document IDs and document text."
    )
    suspend fun searchKnowledgeBase(
        @LLMDescription("The knowledge-base query to search for")
        query: String,
        @LLMDescription("Maximum number of matching documents to return")
        count: Int,
    ): String {
        val safeLimit = max(1, count)
        val request = SimilaritySearchRequest(
            queryText = query,
            limit = safeLimit,
            minScore = 0.0,
        )
        val matches = index.search(request, safeLimit)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { match ->
            "Document ID: ${match.document.id}\nDocument Text: ${match.document.text}"
        }
    }
}

private class DeterministicKnowledgeIndex(
    documents: List<KnowledgeDocument>,
) {
    private val indexedDocuments = documents.map { IndexedDocument(it) }

    fun search(
        request: SimilaritySearchRequest,
        limit: Int,
    ): List<ScoredKnowledgeDocument> {
        val queryTokens = tokenize(request.queryText)
        if (queryTokens.isEmpty()) {
            return emptyList()
        }

        return indexedDocuments
            .asSequence()
            .map { indexed ->
                ScoredKnowledgeDocument(
                    document = indexed.document,
                    score = indexed.score(queryTokens, request.queryText),
                )
            }
            .filter { it.score > 0.0 }
            .sortedWith(
                compareByDescending<ScoredKnowledgeDocument> { it.score }
                    .thenBy { it.document.id }
            )
            .take(limit)
            .toList()
    }

    private class IndexedDocument(
        val document: KnowledgeDocument,
    ) {
        private val normalizedText = normalize(document.text)
        private val normalizedId = normalize(document.id)
        private val tokens = tokenize("${document.id} ${document.text}")

        fun score(queryTokens: Set<String>, rawQuery: String): Double {
            val overlap = queryTokens.intersect(tokens).size.toDouble()
            if (overlap == 0.0) {
                return 0.0
            }

            val union = queryTokens.union(tokens).size.toDouble()
            var score = if (union == 0.0) 0.0 else overlap / union

            val normalizedQuery = normalize(rawQuery)
            if (normalizedQuery.isNotBlank()) {
                if (normalizedText.contains(normalizedQuery)) {
                    score += 0.35
                }
                if (normalizedId.contains(normalizedQuery)) {
                    score += 0.25
                }
            }

            return score
        }
    }
}

private data class ScoredKnowledgeDocument(
    val document: KnowledgeDocument,
    val score: Double,
)

private fun normalize(value: String): String =
    value.lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

private fun tokenize(value: String): Set<String> =
    normalize(value)
        .split(Regex("\\s+"))
        .filter { it.isNotBlank() }
        .toSet()
