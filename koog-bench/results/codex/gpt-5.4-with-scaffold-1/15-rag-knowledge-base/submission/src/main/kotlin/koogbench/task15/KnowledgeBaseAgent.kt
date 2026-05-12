package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequestForceOneTool
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool as KoogTool
import ai.koog.embeddings.base.Embedder
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.files.DocumentProvider
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.storage.InMemoryTextDocumentEmbeddingStorage
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private const val SearchToolName = "search_knowledge_base"
private const val EmbeddingDimensions = 512
private const val MaxSearchResults = 8
private const val MinRelevantScore = 0.16

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val documentProvider = KnowledgeDocumentProvider(documents)
    val storage = InMemoryTextDocumentEmbeddingStorage(
        embedder = DeterministicKnowledgeEmbedder(),
        documentReader = documentProvider,
    )
    storage.add(documents)

    val knowledgeTools = KnowledgeBaseTools(storage)
    val toolRegistry = ToolRegistry {
        tool(
            toolFunction = KnowledgeBaseTools::searchKnowledgeBase,
            thisRef = knowledgeTools,
        )
    }
    val searchTool = toolRegistry.getTool(SearchToolName)

    val agentConfig = AIAgentConfig(
        prompt = prompt("task-15-rag-knowledge-base") {
            system(
                """
                You answer questions using the provided knowledge base.
                Always call the $SearchToolName tool before giving an answer.
                Base the final answer only on tool results.
                If the tool says "No relevant documents", say that the knowledge base does not contain the answer.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    val graphStrategy = strategy<String, String>("knowledge-base-rag") {
        val requestSearch by nodeLLMRequestForceOneTool(tool = searchTool)
        val executeSearch by nodeExecuteTool()
        val answerFromResults by nodeLLMSendToolResult()

        edge(nodeStart forwardTo requestSearch)
        edge(requestSearch forwardTo executeSearch onToolCall(searchTool))
        edge(executeSearch forwardTo answerFromResults)
        edge(answerFromResults forwardTo executeSearch onToolCall(searchTool))
        edge(answerFromResults forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = graphStrategy,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private class KnowledgeDocumentProvider(
    documents: List<KnowledgeDocument>,
) : DocumentProvider<String, KnowledgeDocument> {
    private val documentsById = documents.associateBy(KnowledgeDocument::id)

    override suspend fun document(path: String): KnowledgeDocument? = documentsById[path]

    override suspend fun text(document: KnowledgeDocument): CharSequence = document.text
}

private class KnowledgeBaseTools(
    private val storage: InMemoryTextDocumentEmbeddingStorage<KnowledgeDocument, String>,
) {
    @KoogTool(customName = SearchToolName)
    @LLMDescription("Search the in-memory knowledge base for documents relevant to the user question.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The user question or search query.")
        query: String,
        @LLMDescription("How many matching documents to return.")
        count: Int,
    ): String {
        val results = storage.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = count.coerceIn(1, MaxSearchResults),
                minScore = MinRelevantScore,
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { result ->
            val document = result.document
            "ID: ${document.id}\nText: ${document.text}"
        }
    }
}

private class DeterministicKnowledgeEmbedder : Embedder {
    override suspend fun embed(text: String): Vector {
        val values = DoubleArray(EmbeddingDimensions)
        val tokens = tokenize(text)

        if (tokens.isEmpty()) {
            return Vector(List(EmbeddingDimensions) { 0.0 })
        }

        for (token in tokens) {
            val index = (token.hashCode() and Int.MAX_VALUE) % EmbeddingDimensions
            values[index] += 1.0
        }

        val magnitude = sqrt(values.sumOf { it * it })
        val normalized = if (magnitude == 0.0) {
            values
        } else {
            DoubleArray(values.size) { index -> values[index] / magnitude }
        }

        return Vector(normalized.asList())
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        return 1.0 - embedding1.cosineSimilarity(embedding2)
    }

    private fun tokenize(text: String): List<String> {
        return TokenRegex.findAll(text.lowercase())
            .map { it.value }
            .filter { token -> token.length > 1 && token !in StopWords }
            .toList()
    }
}

private val TokenRegex = Regex("[a-z0-9]+")

private val StopWords = setOf(
    "a",
    "an",
    "and",
    "are",
    "as",
    "at",
    "be",
    "by",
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
    "that",
    "the",
    "this",
    "to",
    "what",
    "when",
    "where",
    "which",
    "who",
    "with",
    "you",
    "your",
)
