package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import kotlinx.serialization.Serializable

data class KnowledgeDocument(val id: String, val text: String)

@Serializable
private data class SearchArgs(val query: String, val count: Int)

private class HashingEmbedder(
    private val dimension: Int = 64,
) : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embedText(document.text)

    override suspend fun embed(text: String): Vector = embedText(text)

    override fun diff(a: Vector, b: Vector): Double = 1.0 - a.cosineSimilarity(b)

    private fun embedText(text: String): Vector {
        val values = DoubleArray(dimension)
        for (token in tokenize(text)) {
            val index = (token.hashCode() and Int.MAX_VALUE) % dimension
            values[index] += 1.0
        }
        return Vector(values.toList())
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
}

private class SearchKnowledgeBaseTool(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : SimpleTool<SearchArgs>(
    SearchArgs.serializer(),
    "search_knowledge_base",
    "Search the knowledge base by similarity.",
) {
    override suspend fun execute(args: SearchArgs): String {
        val limit = if (args.count > 0) args.count else 1
        val request = SimilaritySearchRequest(
            queryText = args.query,
            limit = limit,
            offset = 0,
            minScore = null,
            filterExpression = null,
        )
        val results = storage.search(request).filter { it.score.value > 0.0 }
        if (results.isEmpty()) return "No relevant documents"

        return results.joinToString(separator = "\n") { result ->
            val document = result.document
            "id: ${document.id}\ntext: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(HashingEmbedder())
    storage.add(documents)

    val toolRegistry = ToolRegistry().apply {
        add(SearchKnowledgeBaseTool(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "Answer questions using the knowledge base. Use the search_knowledge_base tool to retrieve relevant documents and cite their ids in your answer.",
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
