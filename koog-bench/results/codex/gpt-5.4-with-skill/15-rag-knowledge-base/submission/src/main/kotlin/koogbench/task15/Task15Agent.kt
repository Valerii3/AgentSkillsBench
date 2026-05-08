package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.ln
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val SYSTEM_PROMPT = """
You answer questions using only the provided knowledge base tool.
For factual questions, call search_knowledge_base before answering.
If the tool says "No relevant documents", say the knowledge base does not contain the answer.
Do not rely on outside knowledge. Base the final answer only on retrieved documents.
"""

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(index))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag-kb") {
            system(SYSTEM_PROMPT.trimIndent())
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}

@LLMDescription("Search the benchmark knowledge base for relevant documents.")
internal class KnowledgeBaseTools(
    private val index: KnowledgeBaseIndex,
) : ToolSet {

    @Tool
    @LLMDescription("Search the knowledge base and return the most relevant document IDs and texts.")
    fun search_knowledge_base(
        @LLMDescription("The user question or search phrase.") query: String,
        @LLMDescription("Maximum number of documents to return.") count: Int,
    ): String = index.formatResults(query = query, count = count)
}

internal class KnowledgeBaseIndex(
    documents: List<KnowledgeDocument>,
) {
    private val embeddingModel = DeterministicEmbeddingModel(documents)
    private val indexedDocuments = documents.map { document ->
        IndexedDocument(
            document = document,
            textTokens = tokenize(document.text),
            idTokens = tokenize(document.id),
            embedding = embeddingModel.embed(document.id, document.text),
        )
    }

    fun formatResults(query: String, count: Int): String {
        val matches = search(query = query, count = count)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { document ->
            buildString {
                append("ID: ")
                append(document.id)
                append('\n')
                append("Text: ")
                append(document.text)
            }
        }
    }

    private fun search(query: String, count: Int): List<KnowledgeDocument> {
        val limit = count.coerceAtLeast(1)
        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty()) {
            return emptyList()
        }

        val queryTokenSet = queryTokens.toSet()
        val queryEmbedding = embeddingModel.embed("", query)
        val matches = indexedDocuments
            .map { indexed ->
                val cosine = dot(queryEmbedding, indexed.embedding)
                val textOverlap = overlapRatio(queryTokenSet, indexed.textTokens)
                val idOverlap = overlapRatio(queryTokenSet, indexed.idTokens)
                val phraseBoost = phraseBoost(queryTokens, indexed.textTokens)
                val score = cosine + (textOverlap * 0.35) + (idOverlap * 0.2) + phraseBoost

                SearchMatch(
                    document = indexed.document,
                    score = score,
                    cosine = cosine,
                    overlap = maxOf(textOverlap, idOverlap),
                )
            }
            .filter { match ->
                match.cosine >= 0.08 || match.overlap >= 0.2 || match.score >= 0.22
            }
            .sortedWith(
                compareByDescending<SearchMatch> { it.score }
                    .thenBy { it.document.id },
            )

        return matches.take(limit).map { it.document }
    }

    private fun overlapRatio(queryTokens: Set<String>, documentTokens: Set<String>): Double {
        if (queryTokens.isEmpty() || documentTokens.isEmpty()) {
            return 0.0
        }

        val overlapCount = queryTokens.count(documentTokens::contains)
        return overlapCount.toDouble() / queryTokens.size.toDouble()
    }

    private fun phraseBoost(queryTokens: List<String>, documentTokens: Set<String>): Double {
        if (queryTokens.size < 2) {
            return 0.0
        }

        val significantMatches = queryTokens.count(documentTokens::contains)
        return if (significantMatches >= 2) 0.08 else 0.0
    }
}

private data class IndexedDocument(
    val document: KnowledgeDocument,
    val textTokens: Set<String>,
    val idTokens: Set<String>,
    val embedding: DoubleArray,
)

private data class SearchMatch(
    val document: KnowledgeDocument,
    val score: Double,
    val cosine: Double,
    val overlap: Double,
)

// A small hashed embedding model keeps retrieval deterministic and fully offline.
private class DeterministicEmbeddingModel(
    documents: List<KnowledgeDocument>,
) {
    private val dimensions = 384
    private val idf = buildIdf(documents)

    fun embed(id: String, text: String): DoubleArray {
        val vector = DoubleArray(dimensions)
        addFeatures(vector, tokenize(text), featureWeight = 1.0)
        addFeatures(vector, tokenize(id), featureWeight = 1.2)
        normalize(vector)
        return vector
    }

    private fun addFeatures(
        vector: DoubleArray,
        tokens: List<String>,
        featureWeight: Double,
    ) {
        if (tokens.isEmpty()) {
            return
        }

        val counts = linkedMapOf<String, Int>()
        for (token in tokens) {
            counts[token] = (counts[token] ?: 0) + 1
        }
        for (index in 0 until tokens.lastIndex) {
            val bigram = "${tokens[index]} ${tokens[index + 1]}"
            counts[bigram] = (counts[bigram] ?: 0) + 1
        }

        for ((feature, count) in counts) {
            val weight = count.toDouble() * (idf[feature] ?: defaultIdf(feature)) * featureWeight
            val primary = bucket(feature)
            val secondary = bucket("$feature#alt")
            vector[primary] += weight
            vector[secondary] -= weight * 0.5
        }
    }

    private fun buildIdf(documents: List<KnowledgeDocument>): Map<String, Double> {
        if (documents.isEmpty()) {
            return emptyMap()
        }

        val documentFrequency = linkedMapOf<String, Int>()
        for (document in documents) {
            val features = linkedSetOf<String>()
            val textTokens = tokenize(document.text)
            val idTokens = tokenize(document.id)
            features += textTokens
            features += idTokens
            for (index in 0 until textTokens.lastIndex) {
                features += "${textTokens[index]} ${textTokens[index + 1]}"
            }
            for (feature in features) {
                documentFrequency[feature] = (documentFrequency[feature] ?: 0) + 1
            }
        }

        val corpusSize = documents.size.toDouble()
        return documentFrequency.mapValues { (_, frequency) ->
            ln((corpusSize + 1.0) / (frequency.toDouble() + 1.0)) + 1.0
        }
    }

    private fun defaultIdf(feature: String): Double {
        return if (' ' in feature) 1.35 else 1.0
    }

    private fun bucket(feature: String): Int {
        var hash = 0x811C9DC5.toInt()
        for (char in feature) {
            hash = hash xor char.code
            hash *= 0x01000193
        }
        return (hash and Int.MAX_VALUE) % dimensions
    }

    private fun normalize(vector: DoubleArray) {
        var sum = 0.0
        for (value in vector) {
            sum += value * value
        }
        if (sum == 0.0) {
            return
        }

        val norm = sqrt(sum)
        for (index in vector.indices) {
            vector[index] /= norm
        }
    }
}

private val tokenRegex = Regex("[a-z0-9]+")

private val stopWords = setOf(
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "by",
    "can",
    "do",
    "does",
    "for",
    "from",
    "get",
    "had",
    "has",
    "have",
    "how",
    "i",
    "in",
    "is",
    "it",
    "me",
    "my",
    "of",
    "on",
    "our",
    "or",
    "that",
    "the",
    "this",
    "to",
    "was",
    "what",
    "when",
    "where",
    "who",
    "with",
    "you",
    "your",
)

private fun tokenize(value: String): List<String> {
    return tokenRegex.findAll(value.lowercase())
        .map { stem(it.value) }
        .filter { token -> token.length >= 2 && token !in stopWords }
        .toList()
}

private fun stem(token: String): String {
    return when {
        token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
        token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
        token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
        token.length > 4 && token.endsWith("es") -> token.dropLast(2)
        token.length > 3 && token.endsWith("s") -> token.dropLast(1)
        else -> token
    }
}

private fun dot(left: DoubleArray, right: DoubleArray): Double {
    var sum = 0.0
    for (index in left.indices) {
        sum += left[index] * right[index]
    }
    return sum
}
