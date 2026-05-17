package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.asTool
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val MINIMUM_SIMILARITY = 0.18
private const val EMBEDDING_DIMENSIONS = 256

private val SYSTEM_PROMPT = """
    You answer questions using the provided knowledge-base search tool.
    For questions about the knowledge base, call search_knowledge_base before answering.
    Base answers on the retrieved documents and do not invent facts that were not retrieved.
    If the tool reports that no relevant documents were found, say that the knowledge base does not contain the answer.
""".trimIndent()

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    documents.forEach { storage.store(it) }

    val tools = ToolRegistry {
        tool(KnowledgeBaseTools(storage)::searchKnowledgeBase.asTool())
    }

    val config = AIAgentConfig(
        prompt = prompt("task15-rag-kb") {
            system(SYSTEM_PROMPT)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = config,
        strategy = singleRunStrategy(),
        toolRegistry = tools,
        installFeatures = installExtraFeatures,
    ).createAgent()
}

private class KnowledgeBaseTools(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for documents relevant to the query and return matching document ids and text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing the information to find.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        if (query.isBlank()) {
            return "No relevant documents"
        }

        val matches = storage.mostRelevantDocuments(
            query = query,
            count = count.coerceAtLeast(1),
            similarityThreshold = MINIMUM_SIMILARITY,
        ).toList()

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
}

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector {
        val buckets = DoubleArray(EMBEDDING_DIMENSIONS)
        val terms = extractTerms(text)

        if (terms.isEmpty()) {
            return Vector(List(EMBEDDING_DIMENSIONS) { 0.0 })
        }

        val frequencies = LinkedHashMap<String, Int>()
        for (term in terms) {
            frequencies[term] = (frequencies[term] ?: 0) + 1
        }

        for ((term, count) in frequencies) {
            val bucket = stableIndex(term)
            buckets[bucket] += count.toDouble()
        }

        normalize(buckets)
        return Vector(buckets.toList())
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val left = embedding1.values
        val right = embedding2.values

        if (left.isEmpty() || right.isEmpty()) {
            return 1.0
        }

        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        val size = minOf(left.size, right.size)

        for (index in 0 until size) {
            val leftValue = left[index]
            val rightValue = right[index]
            dot += leftValue * rightValue
            leftNorm += leftValue * leftValue
            rightNorm += rightValue * rightValue
        }

        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 1.0
        }

        val cosineSimilarity = dot / (sqrt(leftNorm) * sqrt(rightNorm))
        return 1.0 - cosineSimilarity.coerceIn(0.0, 1.0)
    }

    private fun extractTerms(text: String): List<String> {
        val normalized = buildString(text.length) {
            for (char in text.lowercase()) {
                append(
                    when {
                        char.isLetterOrDigit() -> char
                        else -> ' '
                    },
                )
            }
        }

        val words = normalized
            .split(Regex("\\s+"))
            .asSequence()
            .map(::stem)
            .filter { it.length >= 3 && it !in STOP_WORDS }
            .toList()

        if (words.isEmpty()) {
            return emptyList()
        }

        val terms = ArrayList<String>(words.size * 2)
        terms += words
        for (index in 0 until words.lastIndex) {
            terms += words[index] + "_" + words[index + 1]
        }
        return terms
    }

    private fun stem(token: String): String {
        return when {
            token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 4 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") -> token.dropLast(1)
            else -> token
        }
    }

    private fun stableIndex(term: String): Int {
        val hash = term.fold(0) { acc, char -> acc * 31 + char.code }
        return (hash and Int.MAX_VALUE) % EMBEDDING_DIMENSIONS
    }

    private fun normalize(values: DoubleArray) {
        var sumSquares = 0.0
        for (value in values) {
            sumSquares += value * value
        }
        if (sumSquares == 0.0) {
            return
        }

        val norm = sqrt(sumSquares)
        for (index in values.indices) {
            values[index] /= norm
        }
    }

    private companion object {
        private val STOP_WORDS = setOf(
            "the",
            "and",
            "are",
            "for",
            "with",
            "from",
            "that",
            "this",
            "you",
            "your",
            "into",
            "have",
            "has",
            "had",
            "was",
            "were",
            "will",
            "can",
            "not",
            "but",
            "all",
            "any",
            "how",
            "what",
            "when",
            "where",
            "who",
            "why",
            "our",
            "their",
            "them",
            "they",
            "his",
            "her",
            "its",
            "about",
            "after",
            "before",
            "than",
            "then",
            "them",
            "been",
            "being",
            "because",
            "would",
            "could",
            "should",
            "there",
            "here",
        )
    }
}
