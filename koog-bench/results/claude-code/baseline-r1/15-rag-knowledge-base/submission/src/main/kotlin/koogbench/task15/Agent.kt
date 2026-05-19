package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.pow
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val vectorStore = VectorStore(documents)

    return GraphAIAgent.builder(executor)
        .features {
            searchKnowledgeBaseTool(vectorStore)
            installExtraFeatures()
        }
        .build()
}

private fun GraphAIAgent.FeatureContext.searchKnowledgeBaseTool(vectorStore: VectorStore) {
    tool("search_knowledge_base", "Search the knowledge base for relevant documents") {
        param("query", String::class, "The search query", required = true)
        param("count", Int::class, "Number of documents to return", required = true)
    } { args ->
        val query = args["query"] as String
        val count = args["count"] as Int
        vectorStore.search(query, count)
    }
}

private class VectorStore(documents: List<KnowledgeDocument>) {
    private val documents = documents
    private val embeddings = documents.map { it.text.toEmbedding() }

    fun search(query: String, count: Int): String {
        val queryEmbedding = query.toEmbedding()

        val scoredDocs = documents.zip(embeddings)
            .map { (doc, embedding) ->
                val similarity = cosineSimilarity(queryEmbedding, embedding)
                doc to similarity
            }
            .filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(count)

        if (scoredDocs.isEmpty()) {
            return "No relevant documents"
        }

        return scoredDocs.joinToString("\n") { (doc, _) ->
            "ID: ${doc.id}\nContent: ${doc.text}"
        }
    }

    private fun String.toEmbedding(): List<Double> {
        val words = this.lowercase().split(Regex("\\W+")).filter { it.isNotEmpty() }
        val vocab = mutableSetOf<String>()
        documents.forEach { doc ->
            doc.text.lowercase().split(Regex("\\W+")).filter { it.isNotEmpty() }
                .forEach { vocab.add(it) }
        }

        val vocabList = vocab.sorted()
        val vector = DoubleArray(vocabList.size)

        words.forEach { word ->
            val index = vocabList.indexOf(word)
            if (index >= 0) {
                vector[index]++
            }
        }

        return vector.toList()
    }

    private fun cosineSimilarity(a: List<Double>, b: List<Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0

        val maxSize = maxOf(a.size, b.size)
        val aExpanded = a + List(maxSize - a.size) { 0.0 }
        val bExpanded = b + List(maxSize - b.size) { 0.0 }

        var dotProduct = 0.0
        var magA = 0.0
        var magB = 0.0

        for (i in 0 until maxSize) {
            dotProduct += aExpanded[i] * bExpanded[i]
            magA += aExpanded[i].pow(2)
            magB += bExpanded[i].pow(2)
        }

        magA = sqrt(magA)
        magB = sqrt(magB)

        if (magA == 0.0 || magB == 0.0) return 0.0

        return dotProduct / (magA * magB)
    }
}
