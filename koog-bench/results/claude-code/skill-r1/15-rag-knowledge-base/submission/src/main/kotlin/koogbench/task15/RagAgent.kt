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
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

data class KnowledgeDocument(val id: String, val text: String)

private class SimpleEmbedding {
    fun normalize(text: String): List<String> {
        return text.lowercase()
            .split(Regex("\\W+"))
            .filter { it.isNotEmpty() }
    }

    fun cosineSimilarity(query: List<String>, doc: List<String>): Double {
        if (query.isEmpty() || doc.isEmpty()) return 0.0

        val querySet = query.toSet()
        val docSet = doc.toSet()
        val intersection = querySet.intersect(docSet)

        val dotProduct = intersection.size.toDouble()
        val magnitude = Math.sqrt(querySet.size.toDouble() * docSet.size.toDouble())

        return if (magnitude > 0) dotProduct / magnitude else 0.0
    }
}

private class KnowledgeBaseTools(documents: List<KnowledgeDocument>) : ToolSet {
    private val embedding = SimpleEmbedding()
    private val docIndex = documents.map { doc ->
        doc to embedding.normalize(doc.text)
    }

    @Tool
    @LLMDescription("Search the knowledge base for documents matching a query")
    fun search_knowledge_base(
        @LLMDescription("The search query") query: String,
        @LLMDescription("Maximum number of results to return") count: Int
    ): String {
        val normalizedQuery = embedding.normalize(query)

        if (normalizedQuery.isEmpty() || docIndex.isEmpty()) {
            return "No relevant documents"
        }

        val results = docIndex.map { (doc, tokens) ->
            val score = embedding.cosineSimilarity(normalizedQuery, tokens)
            doc to score
        }
            .filter { (_, score) -> score > 0.0 }
            .sortedByDescending { (_, score) -> score }
            .take(count)

        return if (results.isEmpty()) {
            "No relevant documents"
        } else {
            results.joinToString("\n") { (doc, _) ->
                "ID: ${doc.id}\nContent: ${doc.text}"
            }
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(documents))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = LLModel(
            provider = LLMProvider.OpenAI,
            id = "gpt-4",
            capabilities = listOf(
                LLMCapability.Completion,
                LLMCapability.Tools
            ),
            contextLength = 8192L
        ),
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful assistant with access to a knowledge base. Use the search_knowledge_base tool to find relevant information when answering questions.",
        maxIterations = 10
    ) {
        installExtraFeatures()
    }
}
