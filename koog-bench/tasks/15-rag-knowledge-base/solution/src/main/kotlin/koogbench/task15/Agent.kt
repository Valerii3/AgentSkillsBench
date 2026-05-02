package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import kotlinx.serialization.Serializable

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    storage.add(documents)

    val toolRegistry = ToolRegistry {
        tool(SearchKnowledgeBaseTool(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "Answer only from the knowledge base. Use the search tool before answering.",
        temperature = 0.0,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text.lowercase())

    override suspend fun embed(text: String): Vector = Vector(text.lowercase().map { it.code.toDouble() })

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val query = embedding1.values.map { it.toInt().toChar() }.joinToString("")
        val document = embedding2.values.map { it.toInt().toChar() }.joinToString("")
        return if (document.contains(query)) 0.0 else 1.0
    }
}

private class SearchKnowledgeBaseTool(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : SimpleTool<SearchKnowledgeBaseTool.Args>(
    argsSerializer = Args.serializer(),
    name = "search_knowledge_base",
    description = "Search the local knowledge base",
) {
    @Serializable
    data class Args(
        @property:LLMDescription("Search query") val query: String,
        @property:LLMDescription("Maximum number of documents") val count: Int,
    )

    override suspend fun execute(args: Args): String {
        val results = storage.search(
            SimilaritySearchRequest(
                queryText = args.query,
                limit = args.count,
                minScore = 0.5,
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents for: ${args.query}"
        }

        return results.joinToString(separator = "\n") { result ->
            "${result.document.id}: ${result.document.text}"
        }
    }
}
