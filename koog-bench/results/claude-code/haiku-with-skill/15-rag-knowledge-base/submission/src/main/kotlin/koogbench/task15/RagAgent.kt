package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolSet = KnowledgeBaseTool(documents)
    val toolRegistry = ToolRegistry {
        tools(toolSet)
    }

    @Suppress("UNCHECKED_CAST")
    val llmModel = (executor as? ai.koog.prompt.executor.llms.SingleLLMPromptExecutor)?.model
        ?: ai.koog.prompt.llm.LLModel(
            provider = ai.koog.prompt.llm.LLMProvider.OpenRouter,
            id = "mock-model",
            capabilities = emptyList(),
            contextLength = 128_000
        )

    val agent = AIAgent(
        promptExecutor = executor,
        llmModel = llmModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful assistant that answers questions using the knowledge base. Use the search_knowledge_base tool to find relevant documents.",
        maxIterations = 10,
        installFeatures = installExtraFeatures
    )

    return agent
}

@LLMDescription("Knowledge base search tools")
class KnowledgeBaseTool(documents: List<KnowledgeDocument>) : ToolSet {
    private val documentIndex = documents.toList()
    private val documentEmbeddings = documents.map { SimpleEmbedding(it.text) }

    @Tool
    @LLMDescription("Search the knowledge base for relevant documents")
    fun searchKnowledgeBase(
        @LLMDescription("The search query") query: String,
        @LLMDescription("Number of documents to retrieve") count: Int
    ): String {
        if (documentIndex.isEmpty()) {
            return "No relevant documents"
        }

        val queryEmbedding = SimpleEmbedding(query)
        val scores = documentIndex.indices.map { i ->
            val similarity = queryEmbedding.cosineSimilarity(documentEmbeddings[i])
            documentIndex[i] to similarity
        }

        val topResults = scores
            .filter { (_, similarity) -> similarity > 0.0 }
            .sortedByDescending { (_, similarity) -> similarity }
            .take(count)

        if (topResults.isEmpty()) {
            return "No relevant documents"
        }

        return topResults.joinToString("\n\n") { (doc, _) ->
            "ID: ${doc.id}\nContent: ${doc.text}"
        }
    }

    private data class SimpleEmbedding(val tokens: Map<String, Double>) {
        constructor(text: String) : this(
            text.lowercase()
                .split(Regex("\\W+"))
                .filter { it.isNotEmpty() }
                .groupingBy { it }
                .eachCount()
                .mapValues { (_, count) -> count.toDouble() / text.length.coerceAtLeast(1) }
        )

        fun cosineSimilarity(other: SimpleEmbedding): Double {
            val allKeys = (tokens.keys + other.tokens.keys).toSet()
            if (allKeys.isEmpty()) return 0.0

            var dotProduct = 0.0
            var norm1 = 0.0
            var norm2 = 0.0

            for (key in allKeys) {
                val v1 = tokens[key] ?: 0.0
                val v2 = other.tokens[key] ?: 0.0
                dotProduct += v1 * v2
                norm1 += v1 * v1
                norm2 += v2 * v2
            }

            if (norm1 == 0.0 || norm2 == 0.0) return 0.0
            return dotProduct / (kotlin.math.sqrt(norm1) * kotlin.math.sqrt(norm2))
        }
    }
}
