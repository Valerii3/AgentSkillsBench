package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class KnowledgeBaseIndex(
    documents: List<KnowledgeDocument>,
) {
    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val vector: Map<String, Int>,
        val norm: Double,
    )

    private val indexedDocuments: List<IndexedDocument> = documents.map { document ->
        val vector = tokenize(document.text).groupingBy { it }.eachCount()
        IndexedDocument(document, vector, vectorNorm(vector))
    }

    fun search(request: SimilaritySearchRequest): List<KnowledgeDocument> {
        val queryVector = tokenize(request.queryText).groupingBy { it }.eachCount()
        val queryNorm = vectorNorm(queryVector)
        if (queryVector.isEmpty() || queryNorm == 0.0) return emptyList()

        return indexedDocuments.asSequence()
            .map { indexed ->
                val score = cosineSimilarity(queryVector, queryNorm, indexed.vector, indexed.norm)
                indexed.document to score
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedByDescending { it.second }
            .take(request.limit.coerceAtLeast(0))
            .map { it.first }
            .toList()
    }

    private fun tokenize(text: String): List<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
    }

    private fun vectorNorm(vector: Map<String, Int>): Double {
        return sqrt(vector.values.sumOf { value -> value.toDouble() * value })
    }

    private fun cosineSimilarity(
        leftVector: Map<String, Int>,
        leftNorm: Double,
        rightVector: Map<String, Int>,
        rightNorm: Double,
    ): Double {
        if (leftNorm == 0.0 || rightNorm == 0.0) return 0.0

        val sharedTerms = leftVector.keys.intersect(rightVector.keys)
        if (sharedTerms.isEmpty()) return 0.0

        val dotProduct = sharedTerms.sumOf { term ->
            leftVector.getValue(term).toDouble() * rightVector.getValue(term)
        }
        return dotProduct / (leftNorm * rightNorm)
    }
}

private class KnowledgeBaseTools(
    private val index: KnowledgeBaseIndex,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to the query and return matching document IDs and text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query to run against the knowledge base")
        query: String,
        @LLMDescription("Maximum number of matching documents to return")
        count: Int,
    ): String {
        val results = index.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = count.coerceAtLeast(1),
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { document ->
            buildString {
                append(document.id)
                append('\n')
                append(document.text)
            }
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

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You answer questions using only the provided knowledge base.
            Use the search_knowledge_base tool when you need to look up facts.
            Prefer concise answers grounded in the retrieved documents.
        """.trimIndent(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
