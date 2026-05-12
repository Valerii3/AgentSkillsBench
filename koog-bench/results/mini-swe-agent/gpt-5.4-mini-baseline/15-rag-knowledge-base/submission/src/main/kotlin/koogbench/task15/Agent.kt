package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.features.rag.RAG
import ai.koog.agents.features.rag.embedding.EmbeddingModel
import ai.koog.agents.features.rag.vectorstore.VectorStore
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class DeterministicEmbeddingModel : EmbeddingModel {
    override suspend fun embed(text: String): FloatArray {
        val tokens = tokenize(text)
        val dims = 64
        val vector = FloatArray(dims)
        for (token in tokens) {
            val idx = (token.hashCode() and Int.MAX_VALUE) % dims
            vector[idx] += 1f
        }
        val norm = sqrt(vector.fold(0.0) { acc, v -> acc + v * v }).toFloat()
        if (norm > 0f) {
            for (i in vector.indices) vector[i] /= norm
        }
        return vector
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
}

private data class StoredDocument(val doc: KnowledgeDocument, val vector: FloatArray)

private class InMemoryVectorStore(private val embeddingModel: EmbeddingModel) : VectorStore {
    private val docs = mutableListOf<StoredDocument>()

    override suspend fun add(id: String, text: String, metadata: Map<String, String>) {
        docs += StoredDocument(KnowledgeDocument(id, text), embeddingModel.embed(text))
    }

    override suspend fun search(query: String, limit: Int): List<VectorStore.SearchResult> {
        val q = embeddingModel.embed(query)
        return docs.map {
            val sim = cosine(q, it.vector)
            VectorStore.SearchResult(it.doc.id, it.doc.text, sim, emptyMap())
        }.sortedByDescending { it.score }.take(limit)
    }

    private fun cosine(a: FloatArray, b: FloatArray): Double {
        var dot = 0.0
        var na = 0.0
        var nb = 0.0
        for (i in a.indices) {
            dot += a[i] * b[i]
            na += a[i] * a[i]
            nb += b[i] * b[i]
        }
        return if (na == 0.0 || nb == 0.0) 0.0 else dot / (sqrt(na) * sqrt(nb))
    }
}

class RagKnowledgeAgent(private val toolStore: InMemoryVectorStore) {
    @Tool
    suspend fun search_knowledge_base(query: String, count: Int): String {
        val results = toolStore.search(query, count.coerceAtLeast(1))
        if (results.isEmpty() || results.first().score <= 0.0) return "No relevant documents found for query: $query"
        return results.joinToString("\n\n") { "id=${it.id}\ntext=${it.text}" }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val embedder = DeterministicEmbeddingModel()
    val vectorStore = InMemoryVectorStore(embedder)
    documents.forEach { vectorStore.add(it.id, it.text, emptyMap()) }

    val config = AIAgentConfig(
        prompt = prompt("rag-knowledge-base") { system("You answer questions using the search_knowledge_base tool and cite document ids.") },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(config, executor) {
        installExtraFeatures()
        features {
            rag {
                vectorStore = vectorStore
                embeddingModel = embedder
            }
        }
        tool(RagKnowledgeAgent(vectorStore))
    }
}
