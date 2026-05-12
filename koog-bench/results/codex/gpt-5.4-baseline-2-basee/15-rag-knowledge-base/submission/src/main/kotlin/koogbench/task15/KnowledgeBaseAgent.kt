package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.ln
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class InMemoryKnowledgeIndex(documents: List<KnowledgeDocument>) {
    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val termWeights: Map<String, Double>,
        val norm: Double,
    )

    private val indexedDocuments: List<IndexedDocument>
    private val idf: Map<String, Double>

    init {
        val tokenizedDocuments = documents.map { it to tokenize(it.text) }
        val documentFrequency = linkedMapOf<String, Int>()

        for ((_, tokens) in tokenizedDocuments) {
            for (token in tokens.distinct()) {
                documentFrequency[token] = (documentFrequency[token] ?: 0) + 1
            }
        }

        val documentCount = documents.size.coerceAtLeast(1)
        idf = documentFrequency.mapValues { (_, frequency) ->
            ln(1.0 + documentCount.toDouble() / frequency.toDouble())
        }

        indexedDocuments = tokenizedDocuments.map { (document, tokens) ->
            val tf = termFrequency(tokens)
            val weights = tf.mapValues { (term, freq) -> freq * (idf[term] ?: 0.0) }
            IndexedDocument(document, weights, vectorNorm(weights))
        }
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        val requestedCount = count.coerceAtLeast(1)
        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty()) {
            return emptyList()
        }

        val queryTf = termFrequency(queryTokens)
        val queryWeights = queryTf.mapValues { (term, freq) -> freq * (idf[term] ?: 0.0) }
        val queryNorm = vectorNorm(queryWeights)
        if (queryNorm == 0.0) {
            return emptyList()
        }

        return indexedDocuments
            .asSequence()
            .mapNotNull { indexed ->
                val overlap = queryWeights.keys.intersect(indexed.termWeights.keys)
                if (overlap.isEmpty()) {
                    return@mapNotNull null
                }

                val dotProduct = overlap.sumOf { term ->
                    (queryWeights[term] ?: 0.0) * (indexed.termWeights[term] ?: 0.0)
                }
                val score = dotProduct / (queryNorm * indexed.norm)
                if (score <= 0.0) {
                    null
                } else {
                    indexed.document to score
                }
            }
            .sortedByDescending { (_, score) -> score }
            .take(requestedCount)
            .map { (document, _) -> document }
            .toList()
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }

    private fun termFrequency(tokens: List<String>): Map<String, Double> {
        if (tokens.isEmpty()) return emptyMap()

        val counts = linkedMapOf<String, Int>()
        for (token in tokens) {
            counts[token] = (counts[token] ?: 0) + 1
        }

        val total = tokens.size.toDouble()
        return counts.mapValues { (_, count) -> count / total }
    }

    private fun vectorNorm(weights: Map<String, Double>): Double =
        sqrt(weights.values.sumOf { weight -> weight * weight }).takeIf { it > 0.0 } ?: 0.0
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = InMemoryKnowledgeIndex(documents)

    fun search_knowledge_base(query: String, count: Int): String {
        val matches = index.search(query, count)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { document ->
            "ID: ${document.id}\nText: ${document.text}"
        }
    }

    val config = AIAgentConfig(
        prompt = prompt("task-15-rag-knowledge-base") {
            system(
                """
                You answer questions using the provided knowledge base.
                Always call the search_knowledge_base tool before answering.
                Use the tool output as the sole source of truth.
                If the tool returns "No relevant documents", say that you could not find relevant documents.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = config,
    ) {
        tool(::search_knowledge_base)
        installExtraFeatures()
    }
}
