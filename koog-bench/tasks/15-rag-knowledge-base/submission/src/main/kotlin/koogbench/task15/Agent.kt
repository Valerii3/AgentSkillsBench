package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.tool
import ai.koog.embeddings.base.Vector
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.OpenAILLMProvider
import ai.koog.rag.base.mostRelevantDocuments
import ai.koog.rag.vector.DocumentEmbedder
import ai.koog.rag.vector.InMemoryDocumentEmbeddingStorage
import kotlin.math.max
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class KnowledgeDocumentEmbedder : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector = embed(document.text)

    override suspend fun embed(text: String): Vector = Vector(tokenVector(text))

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val left = embedding1.values
        val right = embedding2.values
        val size = max(left.size, right.size)
        if (size == 0) return 1.0

        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0
        for (index in 0 until size) {
            val l = left.getOrElse(index) { 0.0 }
            val r = right.getOrElse(index) { 0.0 }
            dot += l * r
            leftNorm += l * l
            rightNorm += r * r
        }

        if (leftNorm == 0.0 || rightNorm == 0.0) return 1.0
        val cosine = (dot / (sqrt(leftNorm) * sqrt(rightNorm))).coerceIn(-1.0, 1.0)
        return 1.0 - cosine
    }

    private fun tokenVector(text: String): List<Double> {
        val dimension = 128
        val values = DoubleArray(dimension)
        normalizeTokens(text).forEach { token ->
            val bucket = (token.hashCode() and Int.MAX_VALUE) % dimension
            values[bucket] += 1.0
        }
        return values.toList()
    }

    private fun normalizeTokens(text: String): List<String> {
        val stopWords = setOf(
            "a", "an", "and", "are", "as", "at", "be", "by", "for", "from", "in",
            "is", "it", "of", "on", "or", "that", "the", "to", "with", "what",
            "when", "where", "which", "who", "why", "how", "i", "you", "we",
            "they", "this", "these", "those", "please", "tell", "me", "about"
        )
        return Regex("[A-Za-z0-9]+")
            .findAll(text.lowercase())
            .map { it.value }
            .filter { it.length > 1 || it.all(Char::isDigit) }
            .filterNot { it in stopWords }
            .toList()
    }
}

private class KnowledgeBaseSearchTool(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the knowledge base for documents relevant to a query. Returns matching document IDs and text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The search query describing what information is needed")
        query: String,
        @LLMDescription("The maximum number of documents to return")
        count: Int,
    ): String {
        val safeCount = count.coerceAtLeast(0)
        if (safeCount == 0) {
            return "No relevant documents"
        }

        val matches = storage.mostRelevantDocuments(
            query = query,
            count = safeCount,
            similarityThreshold = 0.2,
        ).toList()

        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            matches.forEachIndexed { index, document ->
                if (index > 0) append('\n')
                append("Document ID: ")
                append(document.id)
                append('\n')
                append("Text: ")
                append(document.text)
            }
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(KnowledgeDocumentEmbedder())
    for (document in documents) {
        storage.store(document)
    }

    val searchTool = KnowledgeBaseSearchTool(storage)
    val toolRegistry = ToolRegistry {
        tool(KnowledgeBaseSearchTool::searchKnowledgeBase, thisRef = searchTool)
    }

    val model = LLModel(
        provider = OpenAILLMProvider,
        id = "mock-rag-model",
        capabilities = listOf(LLMCapability.Completion, LLMCapability.Tools),
        contextLength = 8_192,
        maxOutputTokens = 1_024,
    )
    val agentConfig = AIAgentConfig(
        prompt = prompt(id = "rag-knowledge-base-agent") {
            system(
                "You answer questions using the search_knowledge_base tool. " +
                    "Use the tool when you need facts from the knowledge base and answer only from retrieved documents."
            )
        },
        model = model,
        maxAgentIterations = 8,
    )

    val service = AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
    return service.createAgent()
}
