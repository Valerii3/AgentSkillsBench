package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.InMemoryTextDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val EMBEDDING_DIMENSION = 256
private const val RELEVANCE_THRESHOLD = 0.05

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val documentIndex = documents.associateBy { it.id }
    val storage = InMemoryTextDocumentEmbeddingStorage(
        embedder = KnowledgeBaseEmbedder(),
        documentReader = object : DocumentProvider<String, KnowledgeDocument> {
            override suspend fun document(path: String): KnowledgeDocument? = documentIndex[path]

            override suspend fun text(document: KnowledgeDocument): CharSequence = document.text
        },
    )

    for (document in documents) {
        storage.store(document)
    }

    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(storage))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = ai.koog.agents.core.agent.singleRunStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You answer questions using the knowledge base. Use search_knowledge_base when you need facts, and ground your answer only in returned documents.",
        temperature = 0.0,
        maxIterations = 8,
        installFeatures = {
            installExtraFeatures()
        },
    )
}

@LLMDescription("Searches the in-memory knowledge base for documents relevant to the query.")
class KnowledgeBaseTools(
    private val storage: InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base using semantic similarity.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search phrase to match against the corpus.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        if (count <= 0) {
            return "No relevant documents"
        }

        val matches = storage
            .mostRelevantDocuments(
                query = query,
                count = count,
                similarityThreshold = RELEVANCE_THRESHOLD,
            )
            .toList()

        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { document ->
            "id=${document.id}\ntext=${document.text}"
        }
    }
}

private class KnowledgeBaseEmbedder : Embedder {
    override suspend fun embed(text: String): Vector = Vector(vectorize(text))

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val dot = embedding1.values.zip(embedding2.values).sumOf { (left, right) -> left * right }
        val norm1 = sqrt(embedding1.values.sumOf { it * it })
        val norm2 = sqrt(embedding2.values.sumOf { it * it })
        if (norm1 == 0.0 || norm2 == 0.0) {
            return 1.0
        }

        val similarity = (dot / (norm1 * norm2)).coerceIn(-1.0, 1.0)
        return 1.0 - similarity
    }

    private fun vectorize(text: String): List<Double> {
        val vector = DoubleArray(EMBEDDING_DIMENSION)
        val tokens = tokenize(text)

        for (token in tokens) {
            vector[bucket(token)] += 1.0
        }

        for (index in 0 until tokens.lastIndex) {
            vector[bucket("${tokens[index]}|${tokens[index + 1]}")] += 0.5
        }

        return vector.toList()
    }

    private fun tokenize(text: String): List<String> {
        return text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .asSequence()
            .map { it.trim() }
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toList()
    }

    private fun bucket(token: String): Int {
        return (token.hashCode() and Int.MAX_VALUE) % EMBEDDING_DIMENSION
    }

    private companion object {
        val STOP_WORDS = setOf(
            "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "how",
            "i", "in", "is", "it", "of", "on", "or", "that", "the", "this", "to",
            "was", "were", "what", "when", "where", "which", "who", "why", "with",
        )
    }
}
