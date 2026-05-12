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
import kotlin.math.ln
import kotlin.math.sqrt

data class KnowledgeDocument(val id: String, val text: String)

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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = """
            You answer questions using the provided knowledge base.
            Use the search_knowledge_base tool to retrieve relevant documents before answering knowledge questions.
            Base your answer on the tool results.
            If the tool says "No relevant documents", say that no relevant documents were found in the knowledge base.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 8,
    ) {
        installExtraFeatures.invoke(this)
    }
}

@LLMDescription("Searches the in-memory knowledge base for relevant documents.")
private class KnowledgeBaseTools(
    private val index: InMemoryKnowledgeIndex,
) : ToolSet {

    @Tool
    @LLMDescription("Search the knowledge base using a natural-language query and return the most relevant document IDs and text.")
    fun search_knowledge_base(
        @LLMDescription("The question or search phrase to look up in the knowledge base.")
        query: String,
        @LLMDescription("Maximum number of matching documents to return.")
        count: Int,
    ): String {
        val results = index.search(query = query, count = count)
        if (results.isEmpty()) {
            return "No relevant documents"
        }

        return results.joinToString(separator = "\n\n") { document ->
            buildString {
                append("Document ID: ")
                append(document.id)
                append('\n')
                append("Text: ")
                append(document.text)
            }
        }
    }
}

private class InMemoryKnowledgeIndex(
    documents: List<KnowledgeDocument>,
) {
    private val indexedDocuments: List<IndexedDocument>
    private val inverseDocumentFrequency: Map<String, Double>

    init {
        val prepared = documents.map { document ->
            val normalizedText = normalize(document.text)
            IndexedDocument(
                document = document,
                normalizedText = normalizedText,
                tokens = tokenize(normalizedText),
            )
        }

        inverseDocumentFrequency = buildIdf(prepared)
        indexedDocuments = prepared.map { indexed ->
            indexed.copy(vector = buildVector(indexed.tokens, inverseDocumentFrequency))
        }
    }

    fun search(query: String, count: Int): List<KnowledgeDocument> {
        if (count <= 0) return emptyList()

        val normalizedQuery = normalize(query)
        val queryTokens = tokenize(normalizedQuery)
        if (queryTokens.isEmpty()) return emptyList()

        val queryVector = buildVector(queryTokens, inverseDocumentFrequency)

        return indexedDocuments
            .asSequence()
            .map { document ->
                val score = score(query = normalizedQuery, queryTokens = queryTokens, queryVector = queryVector, document = document)
                document to score
            }
            .filter { (_, score) -> score > 0.0 }
            .sortedByDescending { (_, score) -> score }
            .take(count)
            .map { (document, _) -> document.document }
            .toList()
    }

    private fun score(
        query: String,
        queryTokens: List<String>,
        queryVector: Map<String, Double>,
        document: IndexedDocument,
    ): Double {
        val cosine = cosineSimilarity(queryVector, document.vector)
        val tokenOverlap = queryTokens.count { it in document.tokenSet }.toDouble() / queryTokens.size
        val phraseBonus = when {
            document.normalizedText.contains(query) -> 1.0
            queryTokens.size >= 2 && queryTokens.windowed(2).any { pair ->
                document.normalizedText.contains(pair.joinToString(" "))
            } -> 0.35
            else -> 0.0
        }

        return cosine + tokenOverlap + phraseBonus
    }

    private fun buildIdf(documents: List<IndexedDocument>): Map<String, Double> {
        if (documents.isEmpty()) return emptyMap()

        val documentCount = documents.size.toDouble()
        val frequencies = mutableMapOf<String, Int>()
        for (document in documents) {
            for (token in document.tokenSet) {
                frequencies[token] = (frequencies[token] ?: 0) + 1
            }
        }

        return frequencies.mapValues { (_, frequency) ->
            ln(1.0 + documentCount / frequency)
        }
    }

    private fun buildVector(tokens: List<String>, idf: Map<String, Double>): Map<String, Double> {
        if (tokens.isEmpty()) return emptyMap()

        val termFrequency = mutableMapOf<String, Int>()
        for (token in tokens) {
            termFrequency[token] = (termFrequency[token] ?: 0) + 1
        }

        val size = tokens.size.toDouble()
        return termFrequency.mapValues { (token, frequency) ->
            val tf = frequency / size
            tf * (idf[token] ?: 1.0)
        }
    }

    private fun cosineSimilarity(
        left: Map<String, Double>,
        right: Map<String, Double>,
    ): Double {
        if (left.isEmpty() || right.isEmpty()) return 0.0

        val dotProduct = left.entries.sumOf { (token, weight) ->
            weight * (right[token] ?: 0.0)
        }
        if (dotProduct <= 0.0) return 0.0

        val leftMagnitude = sqrt(left.values.sumOf { it * it })
        val rightMagnitude = sqrt(right.values.sumOf { it * it })
        if (leftMagnitude == 0.0 || rightMagnitude == 0.0) return 0.0

        return dotProduct / (leftMagnitude * rightMagnitude)
    }

    private fun normalize(text: String): String =
        text.lowercase()
            .replace(Regex("[^a-z0-9\\s]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun tokenize(text: String): List<String> =
        text.split(' ')
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { canonicalToken(it) }
            .filter { it.isNotBlank() && it !in stopWords }
            .toList()

    private fun canonicalToken(token: String): String =
        when {
            token.length > 4 && token.endsWith("ies") -> token.dropLast(3) + "y"
            token.length > 5 && token.endsWith("ing") -> token.dropLast(3)
            token.length > 4 && token.endsWith("ed") -> token.dropLast(2)
            token.length > 3 && token.endsWith("es") -> token.dropLast(2)
            token.length > 3 && token.endsWith("s") -> token.dropLast(1)
            else -> token
        }

    private companion object {
        private val stopWords = setOf(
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
            "to",
            "what",
            "when",
            "where",
            "which",
            "who",
            "why",
            "with",
            "you",
            "your",
        )
    }

    private data class IndexedDocument(
        val document: KnowledgeDocument,
        val normalizedText: String,
        val tokens: List<String>,
        val vector: Map<String, Double> = emptyMap(),
    ) {
        val tokenSet: Set<String> = tokens.toSet()
    }
}
