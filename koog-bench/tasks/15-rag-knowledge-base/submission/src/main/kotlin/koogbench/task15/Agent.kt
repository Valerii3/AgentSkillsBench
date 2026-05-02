package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.SearchStorage
import ai.koog.rag.base.storage.WriteStorage
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import kotlinx.serialization.Serializable
import java.util.Locale

data class KnowledgeDocument(val id: String, val text: String)

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector =
        embed(document.text.lowercase(Locale.ROOT))

    override suspend fun embed(query: String): Vector {
        val lower = query.lowercase(Locale.ROOT)
        return Vector(lower.map { it.code.toDouble() })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val left = embedding1.values.map { it.toInt().toChar() }.joinToString("")
        val right = embedding2.values.map { it.toInt().toChar() }.joinToString("")
        return if (right.contains(left)) 0.0 else 1.0
    }
}

private class SearchKnowledgeBaseTool(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) : SimpleTool<SearchKnowledgeBaseTool.Args>(
    Args.serializer(),
    "search_knowledge_base",
    "Search the local knowledge base",
) {
    @Serializable
    data class Args(
        @LLMDescription("the search phrase the LLM wants matched against the corpus")
        val query: String,
        @LLMDescription("maximum number of documents to return")
        val count: Int,
    )

    override suspend fun execute(args: Args): String {
        val results = (storage as SearchStorage<KnowledgeDocument>).search(
            SimilaritySearchRequest(
                text = args.query,
                count = args.count,
                threshold = 0.5,
            ),
        )

        if (results.isEmpty()) {
            return "No relevant documents for query: ${args.query}"
        }

        return results.joinToString("\n") { result ->
            val doc = result.document
            "id=${doc.id}; text=${doc.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    (storage as WriteStorage<KnowledgeDocument>).add(documents)

    val toolRegistry = ToolRegistry {
        tool(SearchKnowledgeBaseTool(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt = "Answer only from the knowledge base. Use the search tool before answering.",
    ) {
        installExtraFeatures()
    }
}
