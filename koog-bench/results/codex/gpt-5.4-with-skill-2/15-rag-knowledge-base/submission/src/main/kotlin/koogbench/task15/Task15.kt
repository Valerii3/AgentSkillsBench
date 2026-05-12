package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val stopWords = setOf(
    "a", "an", "and", "are", "as", "at", "be", "by", "do", "for", "from", "how",
    "i", "in", "is", "it", "me", "my", "of", "on", "or", "that", "the", "this",
    "to", "was", "what", "when", "where", "which", "who", "why", "with", "you",
    "your"
)

private data class DocumentEmbedding(
    val id: String,
    val text: String,
    val vector: Map<String, Double>,
)

private data class SearchResult(
    val embedding: DocumentEmbedding,
    val score: Double,
)

private class OfflineDocumentEmbedder {
    fun embed(text: String): Map<String, Double> {
        val counts = linkedMapOf<String, Double>()
        for (token in tokenize(text)) {
            counts[token] = (counts[token] ?: 0.0) + 1.0
        }

        if (counts.isEmpty()) {
            return emptyMap()
        }

        val magnitude = sqrt(counts.values.sumOf { value -> value * value })
        return counts.mapValues { (_, value) -> value / magnitude }
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .map(String::trim)
            .filter { token -> token.length > 1 && token !in stopWords }
            .toList()
}

private class InMemoryDocumentEmbeddingStore(
    documents: List<KnowledgeDocument>,
    private val embedder: OfflineDocumentEmbedder,
) {
    private val embeddings: List<DocumentEmbedding> = documents.map { document ->
        DocumentEmbedding(
            id = document.id,
            text = document.text,
            vector = embedder.embed(document.text),
        )
    }

    fun similaritySearch(query: String, limit: Int): List<SearchResult> {
        val queryVector = embedder.embed(query)
        if (queryVector.isEmpty()) {
            return emptyList()
        }

        return embeddings
            .asSequence()
            .map { embedding ->
                SearchResult(
                    embedding = embedding,
                    score = cosineSimilarity(queryVector, embedding.vector),
                )
            }
            .filter { result -> result.score >= RELEVANCE_THRESHOLD }
            .sortedWith(
                compareByDescending<SearchResult> { it.score }
                    .thenBy { it.embedding.id }
            )
            .take(limit.coerceAtLeast(1))
            .toList()
    }

    private fun cosineSimilarity(
        left: Map<String, Double>,
        right: Map<String, Double>,
    ): Double {
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0
        }

        val smaller = if (left.size <= right.size) left else right
        val larger = if (smaller === left) right else left

        return smaller.entries.sumOf { (token, weight) ->
            weight * (larger[token] ?: 0.0)
        }
    }

    private companion object {
        private const val RELEVANCE_THRESHOLD = 0.12
    }
}

private class SearchKnowledgeBaseTool(
    private val store: InMemoryDocumentEmbeddingStore,
) : SimpleTool<SearchKnowledgeBaseTool.Args>(
    argsSerializer = Args.serializer(),
    name = "search_knowledge_base",
    description = "Search the in-memory knowledge base for relevant documents.",
) {
    @Serializable
    data class Args(
        val query: String,
        val count: Int = 3,
    )

    override suspend fun execute(args: Args): String {
        val results = store.similaritySearch(args.query, args.count)
        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { result ->
            buildString {
                append("ID: ")
                append(result.embedding.id)
                append('\n')
                append("Text: ")
                append(result.embedding.text)
            }
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val embedder = OfflineDocumentEmbedder()
    val store = InMemoryDocumentEmbeddingStore(documents, embedder)
    val toolRegistry = ToolRegistry {
        tool(SearchKnowledgeBaseTool(store))
    }
    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag-agent") {
            system(
                """
                You answer questions using the supplied knowledge-base tool.
                Always call search_knowledge_base before answering knowledge questions.
                Use the tool results as the only factual source.
                If the tool returns "No relevant documents", say that you could not find relevant documents.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = {
            installExtraFeatures(this as GraphAIAgent.FeatureContext)
        },
    )
}
