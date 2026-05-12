package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.vector.InMemoryTextDocumentEmbeddingStorage
import kotlinx.coroutines.flow.toList
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryTextDocumentEmbeddingStorage(
        embedder = DeterministicEmbedder(),
        documentReader = KnowledgeDocumentProvider,
    )

    documents.forEach { document ->
        storage.store(document)
    }

    val tools = ToolRegistry {
        val knowledgeBaseTools = KnowledgeBaseTools(storage)
        tool(knowledgeBaseTools.getTool("search_knowledge_base"))
    }

    val config = AIAgentConfig(
        prompt = prompt("task15-rag-agent") {
            system(
                """
                You answer questions using the search_knowledge_base tool when the user asks about the knowledge base.
                Use the tool to retrieve relevant documents before answering knowledge questions.
                Base your answer on the returned documents and be concise.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = config,
        toolRegistry = tools,
        installFeatures = installExtraFeatures,
    ).createAgent()
}

private object KnowledgeDocumentProvider : DocumentProvider<String, KnowledgeDocument> {
    override suspend fun document(path: String): KnowledgeDocument? = null

    override suspend fun text(document: KnowledgeDocument): CharSequence = document.text
}

private class KnowledgeBaseTools(
    private val storage: InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to a query and return matching document ids with their text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing the information to retrieve.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        val limit = count.coerceAtLeast(1)
        val ranked = storage.rankDocuments(query).toList()
        val relevantDocuments = ranked
            .asSequence()
            .mapNotNull { rankedDocument ->
                val document = extractDocument(rankedDocument) ?: return@mapNotNull null
                val score = extractScore(rankedDocument)
                if (score >= MIN_RELEVANCE_SCORE) document else null
            }
            .take(limit)
            .toList()

        if (relevantDocuments.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            relevantDocuments.forEachIndexed { index, document ->
                if (index > 0) {
                    appendLine()
                    appendLine()
                }
                append("ID: ")
                appendLine(document.id)
                append("Text: ")
                append(document.text)
            }
        }
    }

    private fun extractDocument(rankedDocument: Any): KnowledgeDocument? {
        val getter = rankedDocument.javaClass.methods.firstOrNull { method ->
            method.parameterCount == 0 && method.name == "getDocument"
        } ?: return null
        return getter.invoke(rankedDocument) as? KnowledgeDocument
    }

    private fun extractScore(rankedDocument: Any): Double {
        val scoreGetter = rankedDocument.javaClass.methods.firstOrNull { method ->
            method.parameterCount == 0 && method.name == "getScore"
        } ?: return 0.0
        val score = scoreGetter.invoke(rankedDocument) ?: return 0.0

        return when (score) {
            is Number -> score.toDouble()
            else -> {
                val valueGetter = score.javaClass.methods.firstOrNull { method ->
                    method.parameterCount == 0 && method.name == "getValue"
                } ?: return 0.0
                (valueGetter.invoke(score) as? Number)?.toDouble() ?: 0.0
            }
        }
    }

    private companion object {
        const val MIN_RELEVANCE_SCORE = 0.2
    }
}

private class DeterministicEmbedder : Embedder {
    override suspend fun embed(text: String): Vector {
        val dimensions = DoubleArray(DIMENSIONS)
        tokenize(text).forEach { token ->
            val baseIndex = positiveHash(token) % DIMENSIONS
            val signedBucket = positiveHash("$token#sign")
            val weight = if (signedBucket % 2 == 0) 1.0 else -1.0
            dimensions[baseIndex] += weight

            val secondaryIndex = positiveHash("$token#secondary") % DIMENSIONS
            dimensions[secondaryIndex] += weight * 0.5
        }

        val magnitude = sqrt(dimensions.sumOf { value -> value * value })
        val normalized = if (magnitude == 0.0) {
            dimensions.toList()
        } else {
            dimensions.map { value -> value / magnitude }
        }

        return Vector(normalized)
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val a = embedding1.values
        val b = embedding2.values
        val size = minOf(a.size, b.size)
        var dotProduct = 0.0
        var normA = 0.0
        var normB = 0.0

        for (index in 0 until size) {
            dotProduct += a[index] * b[index]
            normA += a[index] * a[index]
            normB += b[index] * b[index]
        }

        if (normA == 0.0 || normB == 0.0) {
            return 1.0
        }

        val cosineSimilarity = dotProduct / (sqrt(normA) * sqrt(normB))
        return 1.0 - cosineSimilarity.coerceIn(-1.0, 1.0)
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { token -> token.isNotEmpty() }
            .flatMap { token -> expandToken(token) }

    private fun expandToken(token: String): List<String> {
        val base = token.removeSuffix("s").removeSuffix("ed").removeSuffix("ing")
        return buildList {
            add(token)
            if (base.isNotEmpty() && base != token) {
                add(base)
            }
        }
    }

    private fun positiveHash(value: String): Int = value.hashCode() and Int.MAX_VALUE

    private companion object {
        const val DIMENSIONS = 64
    }
}
