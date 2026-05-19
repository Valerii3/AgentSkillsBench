package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.annotation.ExperimentalAgentsApi
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.agents.longtermmemory.feature.LongTermMemory
import ai.koog.agents.longtermmemory.retrieval.SimilaritySearchStrategy
import ai.koog.agents.longtermmemory.storage.InMemoryRecordStorage
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val vectorSize = 128
private val stopWords = setOf(
    "a", "an", "and", "are", "as", "at", "be", "by", "for", "from",
    "how", "i", "in", "is", "it", "of", "on", "or", "that", "the",
    "their", "this", "to", "was", "we", "what", "when", "where", "which",
    "who", "why", "will", "with", "you", "your"
)

private data class IndexedDocument(
    val document: KnowledgeDocument,
    val vector: DoubleArray,
)

private class KnowledgeBaseIndex(documents: List<KnowledgeDocument>) {
    private val indexedDocuments = documents.map { document ->
        IndexedDocument(document = document, vector = embed(document.text))
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (count <= 0 || indexedDocuments.isEmpty()) return emptyList()

        val queryVector = embed(query)
        val ranked = indexedDocuments.map { indexed ->
            indexed.document to cosineSimilarity(queryVector, indexed.vector)
        }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(
                compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }
                    .thenBy { it.first.id }
            )

        return ranked.take(count).map { it.first }
    }

    private fun embed(text: String): DoubleArray {
        val tokens = normalizedTokens(text)
        val vector = DoubleArray(vectorSize)

        if (tokens.isEmpty()) return vector

        tokens.forEach { token ->
            vector[indexFor(token)] += 1.0
        }

        tokens.zipWithNext().forEach { (first, second) ->
            vector[indexFor("$first|$second")] += 2.0
        }

        return vector
    }

    private fun normalizedTokens(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .mapNotNull { token ->
                val cleaned = token.trim().removeSuffix("'s")
                val normalized = when {
                    cleaned.length > 4 && cleaned.endsWith("ing") -> cleaned.dropLast(3)
                    cleaned.length > 3 && cleaned.endsWith("ed") -> cleaned.dropLast(2)
                    cleaned.length > 3 && cleaned.endsWith("es") -> cleaned.dropLast(2)
                    cleaned.length > 3 && cleaned.endsWith("s") -> cleaned.dropLast(1)
                    else -> cleaned
                }
                normalized.takeIf { it.isNotBlank() && it !in stopWords }
            }

    private fun indexFor(token: String): Int {
        val raw = token.hashCode().toLong()
        return ((raw xor (raw ushr 32)).toInt() and Int.MAX_VALUE) % vectorSize
    }

    private fun cosineSimilarity(left: DoubleArray, right: DoubleArray): Double {
        var dot = 0.0
        var leftMagnitude = 0.0
        var rightMagnitude = 0.0

        for (index in left.indices) {
            dot += left[index] * right[index]
            leftMagnitude += left[index] * left[index]
            rightMagnitude += right[index] * right[index]
        }

        if (leftMagnitude == 0.0 || rightMagnitude == 0.0) return 0.0
        return dot / (sqrt(leftMagnitude) * sqrt(rightMagnitude))
    }
}

@LLMDescription("Knowledge base retrieval tools")
public class KnowledgeBaseToolSet(
    private val index: KnowledgeBaseIndex,
) : ToolSet {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the supplied knowledge base for documents relevant to a query.")
    fun searchKnowledgeBase(
        @LLMDescription("The search phrase to match against the corpus.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val matches = index.search(query, count)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { document ->
            "id=${document.id}\ntext=${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(index).asTools())
    }
    val memoryStorage = InMemoryRecordStorage()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer questions using only the supplied knowledge base.
            Use the search_knowledge_base tool before answering.
            Cite the matching document ids in the answer and avoid inventing facts.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 8,
    ) {
        @OptIn(ExperimentalAgentsApi::class)
        install(LongTermMemory) {
            retrieval {
                storage = memoryStorage
                searchStrategy = SimilaritySearchStrategy(topK = 5)
            }
            ingestion {
                storage = memoryStorage
                enableAutomaticIngestion = false
            }
        }

        installExtraFeatures()
    }
}
