package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.core.retrieval.document.DocumentStore

data class KnowledgeDocument(val id: String, val text: String)

private fun deterministicEmbed(text: String): FloatArray {
    val seed = text.hashCode().toLong()
    val dimension = 384
    return FloatArray(dimension) { i ->
        val x = (seed.toFloat() + i) * 73856093f
        val y = java.lang.Float.intBitsToFloat((x * 19349663f).toInt() xor (x * 83492791f).toInt())
        ((y - y.toInt()) + 1f) / 2f
    }
}

private fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
    var dotProduct = 0f
    var normA = 0f
    var normB = 0f

    for (i in a.indices) {
        dotProduct += a[i] * b[i]
        normA += a[i] * a[i]
        normB += b[i] * b[i]
    }

    normA = kotlin.math.sqrt(normA)
    normB = kotlin.math.sqrt(normB)

    return if (normA > 0 && normB > 0) dotProduct / (normA * normB) else 0f
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    data class StoredDoc(val id: String, val text: String, val embedding: FloatArray)

    val storedDocs = documents.map { doc ->
        StoredDoc(doc.id, doc.text, deterministicEmbed(doc.text))
    }

    val agent = GraphAIAgent.build(executor) {
        tool("search_knowledge_base") {
            parameter("query", String::class)
            parameter("count", Int::class)

            execute { args ->
                val query = args["query"] as String
                val count = args["count"] as Int

                val queryEmbedding = deterministicEmbed(query)
                val scored = storedDocs.map { doc ->
                    Pair(doc, cosineSimilarity(queryEmbedding, doc.embedding))
                }

                val results = scored
                    .sortedByDescending { it.second }
                    .take(count)
                    .map { it.first }

                if (results.isEmpty()) {
                    "No relevant documents"
                } else {
                    results.joinToString("\n\n") { doc ->
                        "Document ID: ${doc.id}\nText: ${doc.text}"
                    }
                }
            }
        }

        installExtraFeatures()
    }

    return agent
}
