package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.annotation.ExperimentalAgentsApi
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.agents.longtermmemory.feature.LongTermMemory
import ai.koog.agents.longtermmemory.retrieval.SimilaritySearchStrategy
import ai.koog.agents.longtermmemory.storage.InMemoryRecordStorage
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val agentStrategy = strategy<String, String>("knowledge base rag strategy") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val knowledgeIndex = KnowledgeIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeSearchTools(knowledgeIndex).asTools())
    }
    val longTermMemoryStorage = InMemoryRecordStorage()

    return AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "Use the search_knowledge_base tool to answer questions from the supplied knowledge base. " +
            "Only answer from retrieved documents.",
        maxIterations = 20,
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
    ) {
        @OptIn(ExperimentalAgentsApi::class)
        install(LongTermMemory) {
            retrieval {
                storage = longTermMemoryStorage
                searchStrategy = SimilaritySearchStrategy(topK = 5)
            }
            ingestion {
                storage = longTermMemoryStorage
                enableAutomaticIngestion = false
            }
        }

        installExtraFeatures()
    }
}

@LLMDescription("Annotation-based tools for knowledge base search")
private class KnowledgeSearchTools(
    private val knowledgeIndex: KnowledgeIndex,
) : ToolSet {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the in-memory knowledge base for relevant documents")
    fun searchKnowledgeBase(
        @LLMDescription("Search query")
        query: String,
        @LLMDescription("Maximum number of documents to return")
        count: Int,
    ): String = knowledgeIndex.search(query, count)
}

private class KnowledgeIndex(
    documents: List<KnowledgeDocument>,
) {
    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val vector: Map<String, Int>,
        val norm: Double,
    )

    private val indexedDocuments: List<IndexedDocument> = documents.map { document ->
        val vector = tokenCounts("${document.id} ${document.text}")
        IndexedDocument(
            document = document,
            vector = vector,
            norm = vectorNorm(vector),
        )
    }

    fun search(query: String, count: Int): String {
        if (count <= 0) {
            return "No relevant documents"
        }

        val queryVector = tokenCounts(query)
        val queryNorm = vectorNorm(queryVector)
        if (queryVector.isEmpty() || queryNorm == 0.0) {
            return "No relevant documents"
        }

        val matches = indexedDocuments
            .mapNotNull { indexed ->
                val score = cosineSimilarity(queryVector, queryNorm, indexed.vector, indexed.norm)
                if (score > 0.0) indexed.document to score else null
            }
            .sortedWith(compareByDescending<Pair<KnowledgeDocument, Double>> { it.second }.thenBy { it.first.id })
            .take(count.coerceAtLeast(1))

        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { (document, _) ->
            "${document.id}: ${document.text}"
        }
    }

    private fun tokenCounts(text: String): Map<String, Int> {
        val counts = linkedMapOf<String, Int>()
        for (token in tokenize(text)) {
            counts[token] = (counts[token] ?: 0) + 1
        }
        return counts
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }

    private fun vectorNorm(vector: Map<String, Int>): Double =
        sqrt(vector.values.sumOf { (it * it).toDouble() })

    private fun cosineSimilarity(
        queryVector: Map<String, Int>,
        queryNorm: Double,
        docVector: Map<String, Int>,
        docNorm: Double,
    ): Double {
        if (queryNorm == 0.0 || docNorm == 0.0) return 0.0

        val dotProduct = queryVector.entries.sumOf { (token, weight) ->
            weight * (docVector[token] ?: 0)
        }.toDouble()

        return dotProduct / (queryNorm * docNorm)
    }
}
