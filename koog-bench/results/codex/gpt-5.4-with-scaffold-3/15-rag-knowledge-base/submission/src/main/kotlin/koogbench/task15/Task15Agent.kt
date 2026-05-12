package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val ragStrategy = strategy<String, String>("task15-rag-knowledge-base") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = InMemoryKnowledgeIndex.build(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(index).asTools())
    }

    return AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "Answer questions using the provided knowledge base. " +
            "Use the search_knowledge_base tool before giving factual answers grounded in the corpus.",
        maxIterations = 10,
        strategy = ragStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}

@LLMDescription("Knowledge-base retrieval tools backed by the provided in-memory document corpus.")
internal class KnowledgeBaseToolSet(
    private val index: InMemoryKnowledgeIndex,
) : ToolSet {
    @Tool
    @LLMDescription(
        "Search the in-memory knowledge base for relevant documents. " +
            "Returns matching document IDs and full text, or 'No relevant documents' when nothing matches."
    )
    fun search_knowledge_base(query: String, count: Int): String {
        val effectiveCount = count.coerceAtLeast(1)
        val matches = index.search(query = query, count = effectiveCount)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { match ->
            "Document ID: ${match.document.id}\nDocument Text: ${match.document.text}"
        }
    }
}

internal class InMemoryKnowledgeIndex private constructor(
    private val embeddedDocuments: List<EmbeddedDocument>,
) {
    fun search(query: String, count: Int): List<ScoredDocument> {
        if (count <= 0) {
            return emptyList()
        }

        val queryEmbedding = QueryEmbedding.from(query)
        if (queryEmbedding.weights.isEmpty()) {
            return emptyList()
        }

        return embeddedDocuments
            .mapNotNull { document ->
                val similarity = cosineSimilarity(queryEmbedding.weights, document.embedding.weights)
                if (similarity <= 0.0) {
                    null
                } else {
                    val phraseBoost = phraseBoost(query, document.document)
                    val totalScore = similarity + phraseBoost
                    if (totalScore <= 0.0) null else ScoredDocument(document.document, totalScore)
                }
            }
            .sortedWith(compareByDescending<ScoredDocument> { it.score }.thenBy { it.document.id })
            .take(count)
    }

    companion object {
        fun build(documents: List<KnowledgeDocument>): InMemoryKnowledgeIndex =
            InMemoryKnowledgeIndex(
                documents.map { document ->
                    EmbeddedDocument(
                        document = document,
                        embedding = DocumentEmbedding.from(document),
                    )
                },
            )
    }
}

private data class EmbeddedDocument(
    val document: KnowledgeDocument,
    val embedding: DocumentEmbedding,
)

private data class ScoredDocument(
    val document: KnowledgeDocument,
    val score: Double,
)

private data class QueryEmbedding(
    val weights: Map<String, Double>,
) {
    companion object {
        fun from(query: String): QueryEmbedding = QueryEmbedding(weightTerms(tokenize(query)))
    }
}

private data class DocumentEmbedding(
    val weights: Map<String, Double>,
) {
    companion object {
        fun from(document: KnowledgeDocument): DocumentEmbedding {
            val idTerms = tokenize(document.id.replace('-', ' '))
            val textTerms = tokenize(document.text)
            val combinedTerms = buildList {
                addAll(idTerms)
                addAll(idTerms)
                addAll(textTerms)
            }
            return DocumentEmbedding(weightTerms(combinedTerms))
        }
    }
}

private fun weightTerms(tokens: List<String>): Map<String, Double> {
    if (tokens.isEmpty()) {
        return emptyMap()
    }

    val counts = linkedMapOf<String, Int>()
    tokens.forEach { token ->
        counts[token] = (counts[token] ?: 0) + 1
    }
    val norm = sqrt(counts.values.sumOf { value -> value.toDouble() * value.toDouble() })
    if (norm == 0.0) {
        return emptyMap()
    }

    return counts.mapValues { (_, value) -> value / norm }
}

private fun cosineSimilarity(left: Map<String, Double>, right: Map<String, Double>): Double {
    if (left.isEmpty() || right.isEmpty()) {
        return 0.0
    }

    val (smaller, larger) = if (left.size <= right.size) {
        left to right
    } else {
        right to left
    }

    return smaller.entries.sumOf { (term, leftWeight) ->
        leftWeight * (larger[term] ?: 0.0)
    }
}

private fun phraseBoost(query: String, document: KnowledgeDocument): Double {
    val normalizedQuery = normalizeForPhrase(query)
    if (normalizedQuery.isEmpty()) {
        return 0.0
    }

    val normalizedText = normalizeForPhrase(document.text)
    val normalizedId = normalizeForPhrase(document.id.replace('-', ' '))

    return when {
        normalizedText.contains(normalizedQuery) -> 0.35
        normalizedId.contains(normalizedQuery) -> 0.2
        else -> 0.0
    }
}

private fun normalizeForPhrase(value: String): String =
    value.lowercase()
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()

private fun tokenize(value: String): List<String> =
    normalizeForPhrase(value)
        .split(' ')
        .asSequence()
        .map { it.trim() }
        .filter { it.length >= 2 }
        .filterNot { it in STOP_WORDS }
        .toList()

private val STOP_WORDS = setOf(
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "by",
    "do",
    "for",
    "from",
    "how",
    "i",
    "in",
    "is",
    "it",
    "of",
    "on",
    "or",
    "our",
    "that",
    "the",
    "their",
    "to",
    "we",
    "what",
    "when",
    "where",
    "which",
    "with",
    "you",
    "your",
)
