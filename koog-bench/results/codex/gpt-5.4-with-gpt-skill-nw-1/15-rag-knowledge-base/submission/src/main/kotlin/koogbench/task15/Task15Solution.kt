package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import kotlin.math.ln
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val SYSTEM_PROMPT = """
You answer questions using the knowledge base tool when the answer depends on the supplied documents.
Always inspect the knowledge base before answering document questions.
Use the tool result as the source of truth and answer concisely.
"""

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = InMemoryKnowledgeIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(index))
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = SYSTEM_PROMPT.trimIndent(),
            maxIterations = 8,
        ),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}

@LLMDescription("Tools for searching the in-memory knowledge base.")
private class KnowledgeBaseTools(
    private val index: InMemoryKnowledgeIndex,
) : ToolSet {
    @Tool
    @LLMDescription("Search the knowledge base for relevant documents.")
    fun search_knowledge_base(
        @LLMDescription("The search query to look up in the knowledge base.")
        query: String,
        @LLMDescription("The maximum number of matching documents to return.")
        count: Int,
    ): String = index.search(query = query, count = count)
}

private class InMemoryKnowledgeIndex(
    documents: List<KnowledgeDocument>,
) {
    private val records: List<IndexedDocument>

    init {
        val tokenizedDocuments = documents.map { document ->
            TokenizedDocument(
                document = document,
                tokens = normalize(document.text),
            )
        }

        val documentFrequencies = buildMap<String, Int> {
            tokenizedDocuments
                .asSequence()
                .flatMap { it.tokens.toSet().asSequence() }
                .groupingBy { it }
                .eachCount()
                .forEach(::put)
        }

        val corpusSize = tokenizedDocuments.size.coerceAtLeast(1)
        records = tokenizedDocuments.map { tokenized ->
            val vector = tfIdfVector(tokenized.tokens, documentFrequencies, corpusSize)
            IndexedDocument(
                document = tokenized.document,
                vector = vector,
                norm = vectorNorm(vector),
            )
        }
    }

    fun search(query: String, count: Int): String {
        val limitedCount = count.coerceIn(1, records.size.coerceAtLeast(1))
        val queryTokens = normalize(query)
        if (queryTokens.isEmpty()) {
            return NO_RELEVANT_DOCUMENTS
        }

        val documentFrequencies = records
            .asSequence()
            .flatMap { it.vector.keys.asSequence() }
            .groupingBy { it }
            .eachCount()
        val queryVector = tfIdfVector(queryTokens, documentFrequencies, records.size.coerceAtLeast(1))
        val queryNorm = vectorNorm(queryVector)
        if (queryNorm == 0.0) {
            return NO_RELEVANT_DOCUMENTS
        }

        val matches = records
            .asSequence()
            .map { indexed ->
                ScoredDocument(
                    document = indexed.document,
                    score = cosineSimilarity(queryVector, queryNorm, indexed.vector, indexed.norm),
                )
            }
            .filter { it.score > 0.0 }
            .sortedByDescending { it.score }
            .take(limitedCount)
            .toList()

        if (matches.isEmpty()) {
            return NO_RELEVANT_DOCUMENTS
        }

        return matches.joinToString(separator = "\n\n") { match ->
            "ID: ${match.document.id}\nText: ${match.document.text}"
        }
    }

    private fun tfIdfVector(
        tokens: List<String>,
        documentFrequencies: Map<String, Int>,
        corpusSize: Int,
    ): Map<String, Double> {
        if (tokens.isEmpty()) {
            return emptyMap()
        }

        val termCounts = tokens.groupingBy { it }.eachCount()
        val maxFrequency = termCounts.values.maxOrNull()?.toDouble() ?: 1.0

        return buildMap {
            for ((token, occurrences) in termCounts) {
                val df = documentFrequencies[token] ?: 0
                val tf = occurrences / maxFrequency
                val idf = ln((1.0 + corpusSize) / (1.0 + df)) + 1.0
                put(token, tf * idf)
            }
        }
    }

    private fun cosineSimilarity(
        left: Map<String, Double>,
        leftNorm: Double,
        right: Map<String, Double>,
        rightNorm: Double,
    ): Double {
        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0
        }

        val smaller = if (left.size <= right.size) left else right
        val larger = if (left.size <= right.size) right else left
        val dotProduct = smaller.entries.sumOf { (token, weight) ->
            weight * (larger[token] ?: 0.0)
        }

        return dotProduct / (leftNorm * rightNorm)
    }

    private fun vectorNorm(vector: Map<String, Double>): Double =
        sqrt(vector.values.sumOf { value -> value * value })

    private fun normalize(text: String): List<String> =
        text
            .lowercase()
            .split(NON_WORD_REGEX)
            .asSequence()
            .map(::stemToken)
            .filter { it.length >= 2 }
            .toList()

    private fun stemToken(token: String): String =
        when {
            token.endsWith("ies") && token.length > 4 -> token.dropLast(3) + "y"
            token.endsWith("ing") && token.length > 5 -> token.dropLast(3)
            token.endsWith("ed") && token.length > 4 -> token.dropLast(2)
            token.endsWith("es") && token.length > 4 -> token.dropLast(2)
            token.endsWith("s") && token.length > 3 -> token.dropLast(1)
            else -> token
        }

    private data class TokenizedDocument(
        val document: KnowledgeDocument,
        val tokens: List<String>,
    )

    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val vector: Map<String, Double>,
        val norm: Double,
    )

    private data class ScoredDocument(
        val document: KnowledgeDocument,
        val score: Double,
    )

    private companion object {
        val NON_WORD_REGEX = Regex("[^a-z0-9]+")
        const val NO_RELEVANT_DOCUMENTS = "No relevant documents"
    }
}
