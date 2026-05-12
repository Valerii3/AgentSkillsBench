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
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.math.max

data class KnowledgeDocument(val id: String, val text: String)

@OptIn(ExperimentalAgentsApi::class)
private class KnowledgeBaseSearchToolSet(
    private val index: KnowledgeBaseIndex,
) : ToolSet {
    @Tool
    @LLMDescription("Search the in-memory knowledge base")
    fun search_knowledge_base(query: String, count: Int): String =
        index.search(query, count)
}

private data class IndexedDocument(
    val id: String,
    val text: String,
    val tokens: List<String>,
    val tokenFrequency: Map<String, Int>,
)

private class KnowledgeBaseIndex(documents: List<KnowledgeDocument>) {
    private val indexedDocuments: List<IndexedDocument> = documents.map { document ->
        val tokens = tokenize(document.text)
        IndexedDocument(
            id = document.id,
            text = document.text,
            tokens = tokens,
            tokenFrequency = tokens.groupingBy { it }.eachCount(),
        )
    }

    fun search(query: String, count: Int): String {
        if (count <= 0) return "No relevant documents"

        val queryTokens = tokenize(query)
        if (queryTokens.isEmpty() || indexedDocuments.isEmpty()) {
            return "No relevant documents"
        }

        val ranked = indexedDocuments
            .map { document ->
                val score = scoreDocument(queryTokens, document)
                document to score
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedWith(
                compareByDescending<Pair<IndexedDocument, Double>> { it.second }
                    .thenBy { it.first.id },
            )
            .take(count)

        if (ranked.isEmpty()) return "No relevant documents"

        return ranked.joinToString(separator = "\n\n") { (document, _) ->
            "${document.id}: ${document.text}"
        }
    }

    private fun scoreDocument(queryTokens: List<String>, document: IndexedDocument): Double {
        var score = 0.0
        for (token in queryTokens) {
            val frequency = document.tokenFrequency[token] ?: 0
            if (frequency > 0) {
                score += 1.0 + (frequency - 1) * 0.25
            }
        }

        // Light phrase overlap helps small corpora stay deterministic and
        // still routes the refund query to the policy document.
        val queryText = queryTokens.joinToString(" ")
        if (queryText.isNotEmpty() && document.text.lowercase().contains(queryText)) {
            score += 2.0
        }

        return score
    }

    private fun tokenize(text: String): List<String> =
        text
            .lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.isNotBlank() }
}

private fun buildToolRegistry(index: KnowledgeBaseIndex): ToolRegistry =
    ToolRegistry {
        tools(KnowledgeBaseSearchToolSet(index).asTools())
    }

private val agentStrategy = strategy<String, String>("knowledge-base-rag") {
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

@OptIn(ExperimentalAgentsApi::class)
suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)
    val toolRegistry = buildToolRegistry(index)
    val longTermMemoryStorage = InMemoryRecordStorage()
    val searchStrategy = SimilaritySearchStrategy(topK = max(1, documents.size))

    return AIAgent(
        promptExecutor = executor,
        strategy = agentStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
        install(LongTermMemory) {
            retrieval {
                storage = longTermMemoryStorage
                searchStrategy = searchStrategy
            }
            ingestion {
                storage = longTermMemoryStorage
                enableAutomaticIngestion = false
            }
        }
    }
}
