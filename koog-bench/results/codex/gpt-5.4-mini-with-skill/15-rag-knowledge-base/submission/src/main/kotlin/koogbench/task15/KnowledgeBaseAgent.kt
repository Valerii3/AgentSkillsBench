package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val index = KnowledgeBaseIndex(documents)

    val tools = ToolRegistry {
        tool(SearchKnowledgeBaseTool(index))
    }

    val config = AIAgentConfig(
        prompt = prompt("task15-knowledge-base") {
            system(
                "You answer using only the supplied knowledge base. " +
                    "Always call search_knowledge_base before answering when the question depends on facts."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = chatAgentStrategy(),
        toolRegistry = tools,
        installFeatures = installExtraFeatures,
    )
}

private class SearchKnowledgeBaseTool(
    private val index: KnowledgeBaseIndex,
) : SimpleTool<SearchKnowledgeBaseTool.Args>(
    argsSerializer = Args.serializer(),
    name = "search_knowledge_base",
    description = "Search the in-memory knowledge base for relevant documents.",
) {
    @Serializable
    data class Args(
        val query: String,
        val count: Int = 3,
    )

    override suspend fun execute(args: Args): String {
        val matches = index.search(args.query, args.count)
        if (matches.isEmpty()) {
            return "No relevant documents"
        }

        return matches.joinToString("\n\n") { document ->
            "${document.id}: ${document.text}"
        }
    }
}

private class KnowledgeBaseIndex(
    documents: List<KnowledgeDocument>,
) {
    private val entries: List<EmbeddedDocument> = documents.map { EmbeddedDocument(it, embed(it.id + " " + it.text)) }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (count <= 0) return emptyList()

        val queryVector = embed(query)
        val scored = entries.mapNotNull { entry ->
            val score = similarity(queryVector, entry.embedding)
            if (score <= 0.0) null else entry.document to score
        }

        return scored
            .asSequence()
            .sortedByDescending { it.second }
            .take(count)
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

        val norm = sqrt(counts.values.sumOf { it * it })
        if (norm == 0.0) return counts

        return counts.mapValues { (_, value) -> value / norm }
    }

    private fun similarity(left: Map<String, Double>, right: Map<String, Double>): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0

        val shared = left.keys.intersect(right.keys)
        if (shared.isEmpty()) return 0.0

        return shared.sumOf { token -> left.getValue(token) * right.getValue(token) }
    }

    private fun tokenize(text: String): List<String> =
        text.lowercase()
            .split(NonWordRegex)
            .filter { it.isNotBlank() }

    private data class EmbeddedDocument(
        val document: KnowledgeDocument,
        val embedding: Map<String, Double>,
    )

    private companion object {
        val NonWordRegex = Regex("[^a-z0-9]+")
    }
}
