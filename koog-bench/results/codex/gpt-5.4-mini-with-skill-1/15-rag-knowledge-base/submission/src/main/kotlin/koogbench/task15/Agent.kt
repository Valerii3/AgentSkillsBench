package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class InMemoryKnowledgeIndex(documents: List<KnowledgeDocument>) {
    private val entries: List<EmbeddedDocument> = documents.map { document ->
        EmbeddedDocument(
            document = document,
            vector = embed(document.text)
        )
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        val queryVector = embed(query)
        if (queryVector.isEmpty()) return emptyList()

        return entries.asSequence()
            .map { entry -> entry.document to cosineSimilarity(queryVector, entry.vector) }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }.thenBy { it.first.id })
            .take(count.coerceAtLeast(1))
            .map { it.first }
            .toList()
    }

    private fun embed(text: String): Map<String, Double> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) return emptyMap()

        val counts = linkedMapOf<String, Double>()
        for (token in tokens) {
            counts[token] = (counts[token] ?: 0.0) + 1.0
        }
        return counts
    }

    private fun tokenize(text: String): List<String> =
        TOKEN_REGEX.findAll(text.lowercase())
            .map { it.value }
            .toList()

    private fun cosineSimilarity(left: Map<String, Double>, right: Map<String, Double>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0

        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0

        for ((token, value) in left) {
            leftNorm += value * value
            dot += value * (right[token] ?: 0.0)
        }

        for (value in right.values) {
            rightNorm += value * value
        }

        val denominator = sqrt(leftNorm) * sqrt(rightNorm)
        return if (denominator == 0.0) 0.0 else dot / denominator
    }

    private data class EmbeddedDocument(
        val document: KnowledgeDocument,
        val vector: Map<String, Double>,
    )

    private companion object {
        val TOKEN_REGEX = Regex("[A-Za-z0-9]+")
    }
}

@LLMDescription("Knowledge base search tools for the benchmark corpus")
internal class KnowledgeBaseTools(
    private val index: InMemoryKnowledgeIndex,
) : ToolSet {
    @Tool(customName = "search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for documents relevant to the query.")
    fun searchKnowledgeBase(
        @LLMDescription("Search query") query: String,
        @LLMDescription("Maximum number of documents to return") count: Int,
    ): String {
        val matches = index.search(query = query, count = count)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { document ->
            "${document.id}: ${document.text}"
        }
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = InMemoryKnowledgeIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseTools(index))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
