package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.annotation.ExperimentalAgentsApi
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
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private val ragStrategy = strategy<String, String>("task15-rag-strategy") {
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
    val index = DeterministicKnowledgeIndex(documents)
    val toolRegistry = ToolRegistry {
        tools(KnowledgeBaseToolSet(index).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = ragStrategy,
        toolRegistry = toolRegistry,
    ) {
        @OptIn(ExperimentalAgentsApi::class)
        install(LongTermMemory) {
            retrieval {
                storage = index.storage
                searchStrategy = index.searchStrategy
            }
            ingestion {
                storage = index.storage
                enableAutomaticIngestion = false
            }
        }
        installExtraFeatures()
    }
}

@LLMDescription("Searches the in-memory knowledge base and returns matching document IDs and text.")
private class KnowledgeBaseToolSet(
    private val index: DeterministicKnowledgeIndex,
) : ToolSet {
    @Tool("search_knowledge_base")
    @LLMDescription("Find relevant knowledge-base documents for a user query.")
    fun searchKnowledgeBase(
        @LLMDescription("Natural-language query to search for.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String = index.search(query = query, count = count)
}

@OptIn(ExperimentalAgentsApi::class)
private class DeterministicKnowledgeIndex(
    documents: List<KnowledgeDocument>,
) {
    val storage = InMemoryRecordStorage()
    val searchStrategy = SimilaritySearchStrategy(topK = documents.size.coerceAtLeast(1))

    private val indexedDocuments = documents.map { document ->
        IndexedDocument(
            document = document,
            embedding = embed(document.text),
        )
    }

    fun search(query: String, count: Int): String {
        val normalizedCount = count.coerceAtLeast(1)
        val queryEmbedding = embed(query)
        val matches = indexedDocuments
            .map { indexed ->
                indexed to cosineSimilarity(queryEmbedding, indexed.embedding)
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedByDescending { (_, score) -> score }
            .take(normalizedCount)

        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString(separator = "\n\n") { (indexed, _) ->
            "ID: ${indexed.document.id}\nText: ${indexed.document.text}"
        }
    }

    private fun embed(text: String): Map<String, Double> {
        val tokens = tokenize(text)
        if (tokens.isEmpty()) {
            return emptyMap()
        }

        val total = tokens.size.toDouble()
        return tokens
            .groupingBy { it }
            .eachCount()
            .mapValues { (_, occurrences) -> occurrences / total }
    }

    private fun tokenize(text: String): List<String> =
        TOKEN_REGEX
            .findAll(text.lowercase())
            .map { it.value }
            .toList()

    private fun cosineSimilarity(
        left: Map<String, Double>,
        right: Map<String, Double>,
    ): Double {
        if (left.isEmpty() || right.isEmpty()) {
            return 0.0
        }

        val dotProduct = left.entries.sumOf { (token, weight) ->
            weight * (right[token] ?: 0.0)
        }
        val leftMagnitude = sqrt(left.values.sumOf { it * it })
        val rightMagnitude = sqrt(right.values.sumOf { it * it })
        if (leftMagnitude == 0.0 || rightMagnitude == 0.0) {
            return 0.0
        }

        return dotProduct / (leftMagnitude * rightMagnitude)
    }

    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val embedding: Map<String, Double>,
    )

    private companion object {
        val TOKEN_REGEX = Regex("[a-z0-9]+")
    }
}
