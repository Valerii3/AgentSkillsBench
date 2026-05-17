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
import java.util.Locale

data class KnowledgeDocument(val id: String, val text: String)

private data class IndexedDocument(
    val document: KnowledgeDocument,
    val tokens: Set<String>,
)

private class KnowledgeBaseIndex(documents: List<KnowledgeDocument>) {
    private val indexedDocuments: List<IndexedDocument> = documents.map { document ->
        IndexedDocument(
            document = document,
            tokens = tokenize("${document.id} ${document.text}")
        )
    }

    fun search(request: SimilaritySearchRequest): List<KnowledgeDocument> {
        val queryTokens = tokenize(request.queryText)
        if (queryTokens.isEmpty()) return emptyList()

        val limit = request.limit.coerceAtLeast(0)
        if (limit == 0) return emptyList()

        return indexedDocuments
            .mapNotNull { indexed ->
                val score = jaccard(queryTokens, indexed.tokens)
                if (score > 0.0) indexed.document to score else null
            }
            .sortedWith(
                compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }
                    .thenBy { it.first.id }
            )
            .take(limit)
            .map { it.first }
            .toList()
    }

    private fun tokenize(text: String): Set<String> {
        return text
            .lowercase(Locale.ROOT)
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() }
            .map(::normalizeToken)
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun normalizeToken(token: String): String {
        if (token.length > 3 && token.endsWith('s') && !token.endsWith("ss")) {
            return token.dropLast(1)
        }
        return token
    }

    private fun jaccard(left: Set<String>, right: Set<String>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val intersectionSize = left.intersect(right).size
        if (intersectionSize == 0) return 0.0
        val unionSize = left.union(right).size
        return intersectionSize.toDouble() / unionSize.toDouble()
    }
}

@LLMDescription("Searches the in-memory knowledge base for the most relevant documents.")
private class KnowledgeBaseTools(
    private val index: KnowledgeBaseIndex,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to a query. Returns matching document ids and text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing what information is needed.")
        query: String,
        @LLMDescription("The maximum number of matching documents to return.")
        count: Int,
    ): String {
        val results = index.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = count.coerceAtLeast(0)
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { document ->
            "${document.id}: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(index))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag-knowledge-base") {
            system(
                "You answer questions using the provided knowledge base. " +
                    "Call search_knowledge_base when you need facts, then answer only from the returned documents."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry
    ) {
        installExtraFeatures()
    }
}
