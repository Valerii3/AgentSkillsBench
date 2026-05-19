package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tool.Tool
import ai.koog.prompt.executor.model.PromptExecutor

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val retriever = KnowledgeBaseRetriever(documents)

    val agent = GraphAIAgent.create<String, String>(executor)

    agent.tools {
        tool("search_knowledge_base") {
            description = "Search the knowledge base for relevant documents"
            parameter("query", "string", "The search query")
            parameter("count", "integer", "Number of results to return")
            execute { query: String, count: Int ->
                retriever.search(query, count)
            }
        }
    }

    agent.features.apply(installExtraFeatures)
    return agent
}

class KnowledgeBaseRetriever(private val documents: List<KnowledgeDocument>) {
    private val tokenizedDocs = documents.associate { doc ->
        doc.id to tokenize(doc.text)
    }

    fun search(query: String, count: Int): String {
        if (documents.isEmpty()) {
            return "No relevant documents"
        }

        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty()) {
            return "No relevant documents"
        }

        val scores = documents.map { doc ->
            doc.id to calculateSimilarity(queryTokens, tokenizedDocs[doc.id] ?: emptySet())
        }.filter { it.second > 0.0 }
            .sortedByDescending { it.second }
            .take(count)

        if (scores.isEmpty()) {
            return "No relevant documents"
        }

        val results = scores.mapNotNull { (docId, _) ->
            documents.find { it.id == docId }
        }

        return results.joinToString("\n") { doc ->
            "Document ID: ${doc.id}\nContent: ${doc.text}"
        }
    }

    private fun tokenize(text: String): Set<String> {
        return text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun calculateSimilarity(set1: Set<String>, set2: Set<String>): Double {
        if (set1.isEmpty() || set2.isEmpty()) {
            return 0.0
        }
        val intersection = set1.intersect(set2).size.toDouble()
        val union = set1.union(set2).size.toDouble()
        return intersection / union
    }
}
