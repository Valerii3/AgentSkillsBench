package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.base.storage.search.SearchResult
import ai.koog.rag.vector.storage.InMemoryTextDocumentEmbeddingStorage
import kotlinx.serialization.Serializable
import kotlin.math.sqrt
import kotlin.reflect.typeOf

data class KnowledgeDocument(val id: String, val text: String)

@OptIn(ExperimentalStdlibApi::class)
suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val documentProvider = KnowledgeDocumentProvider(documents)
    val storage = InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>(
        embedder = OfflineKnowledgeEmbedder(),
        documentReader = documentProvider,
    )
    storage.add(documents, namespace = null)

    val toolRegistry = ToolRegistry {
        tool(SearchKnowledgeBaseTool(storage))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("task15-rag-kb") {
            system(
                """
                You answer questions using the provided search tool.
                Always call search_knowledge_base before answering knowledge questions.
                Base the answer only on retrieved documents and cite the document ids you used.
                If the tool says "No relevant documents", say that you do not know from the knowledge base.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return GraphAIAgent(
        inputType = typeOf<String>(),
        outputType = typeOf<String>(),
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = ai.koog.agents.ext.agent.chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private class KnowledgeDocumentProvider(
    documents: List<KnowledgeDocument>,
) : DocumentProvider<String, KnowledgeDocument> {
    private val documentsById = documents.associateBy(KnowledgeDocument::id)

    override suspend fun document(path: String): KnowledgeDocument =
        requireNotNull(documentsById[path]) { "Unknown knowledge document id: $path" }

    override suspend fun text(document: KnowledgeDocument): CharSequence = document.text
}

@Serializable
private data class SearchKnowledgeBaseArgs(
    val query: String,
    val count: Int,
)

private class SearchKnowledgeBaseTool(
    private val storage: InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>,
) : SimpleTool<SearchKnowledgeBaseArgs>(
    argsSerializer = SearchKnowledgeBaseArgs.serializer(),
    name = "search_knowledge_base",
    description = "Search the knowledge base for the most relevant documents for a query.",
) {
    override suspend fun execute(args: SearchKnowledgeBaseArgs): String {
        val cleanedQuery = args.query.trim()
        if (cleanedQuery.isEmpty()) {
            return "No relevant documents"
        }

        val results = storage.search(
            request = SimilaritySearchRequest(
                queryText = cleanedQuery,
                limit = args.count.coerceAtLeast(1),
                minScore = minimumScoreFor(cleanedQuery),
            ),
            namespace = null,
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { result ->
            formatResult(result)
        }
    }

    private fun formatResult(result: SearchResult<KnowledgeDocument>): String =
        "id: ${result.document.id}\ntext: ${result.document.text}"

    private fun minimumScoreFor(query: String): Double {
        val tokenCount = tokenize(
            query
                .lowercase()
                .map { char -> if (char.isLetterOrDigit()) char else ' ' }
                .joinToString(separator = "")
                .trim()
                .replace(Regex("\\s+"), " ")
        ).size
        return when {
            tokenCount >= 4 -> 0.20
            tokenCount >= 2 -> 0.24
            else -> 0.30
        }
    }
}

private class OfflineKnowledgeEmbedder : Embedder {
    override suspend fun embed(text: String): Vector {
        val values = MutableList(DIMENSIONS) { 0.0 }
        val features = featuresFor(text)

        for ((feature, weight) in features) {
            val hash = feature.hashCode()
            val index = positiveMod(hash, DIMENSIONS)
            val sign = if (((hash ushr 1) and 1) == 0) 1.0 else -1.0
            values[index] += weight * sign
        }

        val magnitude = sqrt(values.sumOf { it * it })
        if (magnitude == 0.0) {
            return Vector(values)
        }

        return Vector(values.map { it / magnitude })
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double =
        1.0 - embedding1.cosineSimilarity(embedding2)

    private fun featuresFor(text: String): List<Pair<String, Double>> {
        val normalized = normalize(text)
        if (normalized.isEmpty()) {
            return emptyList()
        }

        val tokens = tokenize(normalized)
        val features = ArrayList<Pair<String, Double>>(tokens.size * 4)

        for (token in tokens) {
            features += "tok:$token" to 1.0
        }

        for (i in 0 until tokens.lastIndex) {
            features += "bi:${tokens[i]}_${tokens[i + 1]}" to 2.5
        }

        for (i in 0 until maxOf(0, normalized.length - 2)) {
            val trigram = normalized.substring(i, i + 3)
            if (' ' !in trigram) {
                features += "tri:$trigram" to 0.5
            }
        }

        return features
    }

    private fun normalize(text: String): String =
        text
            .lowercase()
            .map { char -> if (char.isLetterOrDigit()) char else ' ' }
            .joinToString(separator = "")
            .trim()
            .replace(WHITESPACE_REGEX, " ")

    companion object {
        private const val DIMENSIONS = 512
        private val WHITESPACE_REGEX = Regex("\\s+")

        private fun positiveMod(value: Int, mod: Int): Int {
            val remainder = value % mod
            return if (remainder >= 0) remainder else remainder + mod
        }
    }
}

private fun tokenize(text: String): List<String> =
    text
        .split(' ')
        .filter(String::isNotEmpty)
