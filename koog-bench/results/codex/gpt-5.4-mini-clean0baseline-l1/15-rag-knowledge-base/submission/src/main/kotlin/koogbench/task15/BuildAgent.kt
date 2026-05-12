package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class KnowledgeDocument(val id: String, val text: String)

private data class EmbeddedDocument(
    val document: KnowledgeDocument,
    val embedding: Map<String, Int>,
)

private class InMemoryKnowledgeBase(documents: List<KnowledgeDocument>) {
    private val embeddedDocuments: List<EmbeddedDocument> = documents.map { doc ->
        EmbeddedDocument(doc, embed(doc.text))
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (count <= 0) return emptyList()
        val queryEmbedding = embed(query)
        return embeddedDocuments
            .asSequence()
            .map { it.document to cosineSimilarity(queryEmbedding, it.embedding) }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(count)
            .map { it.first }
            .toList()
    }

    private fun embed(text: String): Map<String, Int> {
        val counts = linkedMapOf<String, Int>()
        text.lowercase(Locale.US)
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
            .forEach { token -> counts[token] = (counts[token] ?: 0) + 1 }
        return counts
    }

    private fun cosineSimilarity(left: Map<String, Int>, right: Map<String, Int>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0
        val dot = left.entries.sumOf { (token, leftCount) -> leftCount * (right[token] ?: 0) }.toDouble()
        if (dot == 0.0) return 0.0
        val leftNorm = kotlin.math.sqrt(left.values.sumOf { it.toDouble() * it.toDouble() })
        val rightNorm = kotlin.math.sqrt(right.values.sumOf { it.toDouble() * it.toDouble() })
        return if (leftNorm == 0.0 || rightNorm == 0.0) 0.0 else dot / (leftNorm * rightNorm)
    }
}

private class KnowledgeSearchTool(private val knowledgeBase: InMemoryKnowledgeBase) {
    @Suppress("unused")
    suspend fun search_knowledge_base(query: String, count: Int): String = withContext(Dispatchers.Default) {
        val results = knowledgeBase.search(query, count)
        if (results.isEmpty()) {
            "No relevant documents"
        } else {
            results.joinToString(separator = "\n\n") { doc ->
                "ID: ${doc.id}\nTEXT: ${doc.text}"
            }
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val knowledgeBase = InMemoryKnowledgeBase(documents)
    val searchTool = KnowledgeSearchTool(knowledgeBase)

    val config = AIAgentConfig(
        prompt = prompt("task15-rag") {
            system(
                "You answer questions using the knowledge base. " +
                    "When you need facts, call search_knowledge_base and answer only from the returned documents."
            )
        },
        model = mockk(relaxed = true),
        maxAgentIterations = 8,
    )

    return GraphAIAgent(executor, config) {
        installExtraFeatures()
        tool(searchTool, "search_knowledge_base")
    }
}
