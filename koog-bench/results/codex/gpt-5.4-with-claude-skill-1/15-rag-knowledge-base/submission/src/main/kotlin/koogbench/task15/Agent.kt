package koogbench.task15

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.rag.base.storage.search.SimilaritySearchRequest
import ai.koog.rag.vector.embedder.DocumentEmbedder
import ai.koog.rag.vector.storage.InMemoryDocumentEmbeddingStorage
import ai.koog.embeddings.base.Vector
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

private class OfflineKnowledgeEmbedder(
    private val dimensions: Int = 512,
) : DocumentEmbedder<KnowledgeDocument> {
    override suspend fun embed(document: KnowledgeDocument): Vector {
        return embed(document.text)
    }

    override suspend fun embed(text: String): Vector {
        val weights = DoubleArray(dimensions)
        val normalized = normalize(text)
        val tokens = tokenize(normalized)
        val coreTokens = tokens.filterNot(::isStopWord).map(::stem).filter(String::isNotBlank)
        val semanticTokens = if (coreTokens.isNotEmpty()) coreTokens else tokens.map(::stem)

        semanticTokens.forEach { token ->
            addFeature(weights, "tok:$token", 3.0)
        }

        semanticTokens.zipWithNext().forEach { (first, second) ->
            addFeature(weights, "bigram:$first $second", 6.0)
        }

        trigrams(normalized.replace(" ", "")).forEach { gram ->
            addFeature(weights, "tri:$gram", 0.75)
        }

        return Vector(normalize(weights))
    }

    override fun diff(embedding1: Vector, embedding2: Vector): Double {
        val similarity = cosineSimilarity(embedding1.values, embedding2.values)
        return 1.0 - similarity
    }

    private fun addFeature(weights: DoubleArray, feature: String, value: Double) {
        val index = (feature.hashCode() and Int.MAX_VALUE) % dimensions
        weights[index] += value
    }

    private fun normalize(text: String): String {
        return buildString(text.length) {
            text.lowercase().forEach { ch ->
                append(
                    when {
                        ch.isLetterOrDigit() -> ch
                        ch.isWhitespace() -> ' '
                        else -> ' '
                    }
                )
            }
        }.trim().replace(WHITESPACE_REGEX, " ")
    }

    private fun tokenize(text: String): List<String> = if (text.isBlank()) emptyList() else text.split(' ')

    private fun trigrams(text: String): List<String> {
        if (text.length < 3) {
            return if (text.isBlank()) emptyList() else listOf(text)
        }

        return buildList(text.length - 1) {
            for (index in 0..text.length - 3) {
                add(text.substring(index, index + 3))
            }
        }
    }

    private fun normalize(values: DoubleArray): List<Double> {
        val norm = sqrt(values.sumOf { it * it })
        if (norm == 0.0) {
            return values.map { 0.0 }
        }
        return values.map { it / norm }
    }

    private fun cosineSimilarity(left: List<Double>, right: List<Double>): Double {
        val size = minOf(left.size, right.size)
        var dot = 0.0
        var leftNorm = 0.0
        var rightNorm = 0.0

        for (index in 0 until size) {
            val l = left[index]
            val r = right[index]
            dot += l * r
            leftNorm += l * l
            rightNorm += r * r
        }

        if (leftNorm == 0.0 || rightNorm == 0.0) {
            return 0.0
        }

        return dot / (sqrt(leftNorm) * sqrt(rightNorm))
    }

    private fun stem(token: String): String {
        return when {
            token.length > 5 && token.endsWith("ies") -> token.dropLast(3) + "y"
            token.length > 4 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 3 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 3 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") -> token.dropLast(1)
            else -> token
        }
    }

    private fun isStopWord(token: String): Boolean = token in STOP_WORDS

    private companion object {
        private val WHITESPACE_REGEX = "\\s+".toRegex()

        private val STOP_WORDS = setOf(
            "a", "an", "and", "are", "as", "at", "be", "but", "by",
            "do", "does", "for", "from", "how", "i", "if", "in", "into",
            "is", "it", "me", "my", "of", "on", "or", "our", "the",
            "their", "them", "there", "they", "this", "to", "was", "we",
            "what", "when", "where", "which", "who", "why", "with", "you",
            "your"
        )
    }
}

private class KnowledgeBaseTools(
    private val storage: InMemoryDocumentEmbeddingStorage<KnowledgeDocument>,
) {
    @Tool("search_knowledge_base")
    @LLMDescription("Search the supplied knowledge base and return the most relevant documents with their ids and full text.")
    suspend fun searchKnowledgeBase(
        @LLMDescription("The phrase or question to search for in the knowledge base.")
        query: String,
        @LLMDescription("The maximum number of documents to return.")
        count: Int,
    ): String {
        if (query.isBlank() || count <= 0) {
            return "No relevant documents"
        }

        val results = storage.search(
            SimilaritySearchRequest(
                queryText = query,
                limit = count,
                minScore = minimumScoreFor(query),
            )
        )

        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return buildString {
            append("Relevant documents:\n")
            results.forEachIndexed { index, result ->
                if (index > 0) {
                    append('\n')
                }
                append("id: ")
                append(result.document.id)
                append('\n')
                append("text: ")
                append(result.document.text)
                append('\n')
            }
        }.trimEnd()
    }

    private fun minimumScoreFor(query: String): Double {
        val keywordCount = query
            .lowercase()
            .split(WORD_SPLIT_REGEX)
            .filter(String::isNotBlank)
            .filterNot { it in QUERY_STOP_WORDS }
            .size

        return when {
            keywordCount >= 4 -> 0.28
            keywordCount >= 2 -> 0.24
            else -> 0.20
        }
    }

    private companion object {
        private val WORD_SPLIT_REGEX = "[^a-z0-9]+".toRegex()
        private val QUERY_STOP_WORDS = setOf(
            "a", "an", "are", "do", "for", "how", "i", "is", "of", "the",
            "to", "what", "when", "where", "which", "who", "why", "with"
        )
    }
}

suspend fun buildAgent(
    executor: PromptExecutor,
    documents: List<KnowledgeDocument>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val storage = InMemoryDocumentEmbeddingStorage(OfflineKnowledgeEmbedder())
    if (documents.isNotEmpty()) {
        storage.add(documents)
    }

    val toolset = KnowledgeBaseTools(storage)
    val tools = ToolRegistry {
        tool(KnowledgeBaseTools::searchKnowledgeBase, toolset)
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You answer questions using the provided tool when the answer depends on the knowledge base.
            Call `search_knowledge_base` to retrieve evidence before answering knowledge-base questions.
            Base the final answer only on retrieved documents and cite document ids in the response.
            If the tool says `No relevant documents`, say that you do not know from the knowledge base.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = config,
        strategy = singleRunStrategy(),
        toolRegistry = tools,
        installFeatures = installExtraFeatures,
    ).createAgent()
}
