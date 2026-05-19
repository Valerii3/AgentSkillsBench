package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.asTool
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.SearchStorage
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.backend.InMemoryVectorStorageBackend
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.EmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val embedder = KnowledgeDocumentEmbedder()
    val storage = EmbeddingStorage(
        embedder = embedder,
        storage = InMemoryVectorStorageBackend(),
    )
    storage.add(documents)

    val searchTool = SearchKnowledgeBaseTool(storage)
    val toolRegistry = ToolRegistry {
        tool(searchTool::searchKnowledgeBase.asTool())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You answer questions using the knowledge base tool when the user asks about facts or policies.
            Call `search_knowledge_base` before answering knowledge questions.
            Cite the retrieved document ids in your answer when the tool returns matching documents.
            If the tool reports no relevant documents, say that you do not know from the provided knowledge base.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 8,
    ) {
        installExtraFeatures()
    }
}

class SearchKnowledgeBaseTool(
    private val storage: SearchStorage<KnowledgeDocument, SimilaritySearchRequest>,
) {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for documents relevant to a query.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search phrase that should be matched against the knowledge base.")
        query: String,
        @LLMDescription("Maximum number of documents to return.")
        count: Int,
    ): String {
        if (query.isBlank() || count <= 0) {
            return "No relevant documents"
        }

        val results = storage.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = count.coerceAtLeast(1),
                minScore = null,
            ),
        )

        val relevant = results.filter { it.score.value >= MIN_RELEVANCE_SCORE }
        if (relevant.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            relevant.forEachIndexed { index, result ->
                if (index > 0) {
                    appendLine()
                }
                append("id: ")
                append(result.document.id)
                appendLine()
                append("text: ")
                append(result.document.text)
            }
        }
    }

    private companion object {
        const val MIN_RELEVANCE_SCORE = 0.15
    }
}

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(
        buildString {
            append(document.id)
            append(' ')
            append(document.text)
        },
    )

    override suspend fun embed(text: String): Vector {
        val normalized = normalize(text)
        if (normalized.isEmpty()) {
            return zeroVector()
        }

        val values = MutableList(DIMENSIONS) { 0.0 }
        val tokens = normalized.split(' ').filter { it.isNotBlank() }
        if (tokens.isEmpty()) {
            return zeroVector()
        }

        for (token in tokens) {
            addFeature(values, "w:$token", 1.0)
        }
        for (i in 0 until tokens.lastIndex) {
            addFeature(values, "b:${tokens[i]}_${tokens[i + 1]}", 2.0)
        }
        val joined = tokens.joinToString(separator = "_")
        addCharacterTrigrams(values, joined)

        val magnitude = sqrt(values.sumOf { it * it })
        if (magnitude == 0.0) {
            return zeroVector()
        }

        return Vector(values.map { it / magnitude })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double =
        1.0 - embedding1.cosineSimilarity(embedding2)

    private fun addCharacterTrigrams(values: MutableList<Double>, text: String) {
        if (text.length < 3) {
            addFeature(values, "c:$text", 0.5)
            return
        }
        for (start in 0..text.length - 3) {
            addFeature(values, "c:${text.substring(start, start + 3)}", 0.35)
        }
    }

    private fun addFeature(values: MutableList<Double>, feature: String, weight: Double) {
        val index = (feature.hashCode() and Int.MAX_VALUE) % DIMENSIONS
        values[index] += weight
    }

    private fun normalize(text: String): String = buildString(text.length) {
        var lastWasSpace = true
        for (raw in text.lowercase()) {
            val c = when {
                raw.isLetterOrDigit() -> raw
                else -> ' '
            }
            if (c == ' ') {
                if (!lastWasSpace) {
                    append(' ')
                }
                lastWasSpace = true
            } else {
                append(c)
                lastWasSpace = false
            }
        }
    }.trim()

    private fun zeroVector(): Vector = Vector(List(DIMENSIONS) { 0.0 })

    private companion object {
        const val DIMENSIONS = 256
    }
}
