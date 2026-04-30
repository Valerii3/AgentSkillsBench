package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.datetime.LocalDateTime
import kotlinx.serialization.Serializable

@Serializable
enum class TransactionCategory(val title: String) {
    FOOD_AND_DINING("Food & Dining"),
    GROCERIES("Groceries"),
    SHOPPING("Shopping"),
    ENTERTAINMENT("Entertainment");

    companion object {
        fun fromString(v: String): TransactionCategory? = entries.find { it.title == v }
    }
}

@Serializable
data class Transaction(
    val merchant: String,
    val amount: Double,
    val category: TransactionCategory,
    val date: LocalDateTime,
)

val sampleTransactions = listOf(
    Transaction("Starbucks",    5.99,  TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 22, 8, 30)),
    Transaction("Subway",       12.49, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 19, 13, 15)),
    Transaction("Olive Garden", 89.50, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 12, 19, 15)),
    Transaction("Whole Foods",  89.75, TransactionCategory.GROCERIES,       LocalDateTime(2025, 5, 20, 16, 20)),
    Transaction("Aldi",         76.45, TransactionCategory.GROCERIES,       LocalDateTime(2025, 5, 13, 17, 30)),
    Transaction("Netflix",      15.99, TransactionCategory.ENTERTAINMENT,   LocalDateTime(2025, 5, 21, 12,  0)),
)

@LLMDescription("Tools for analyzing transaction history")
class TransactionAnalysisTools : ToolSet {

    @Tool
    @LLMDescription("Retrieves transactions filtered by userId, category, start/end date.")
    fun getTransactions(
        @LLMDescription("user id") userId: String? = null,
        @LLMDescription("category title") category: String? = null,
        @LLMDescription("start YYYY-MM-DD") startDate: String? = null,
        @LLMDescription("end YYYY-MM-DD") endDate: String? = null,
    ): String {
        var txs = sampleTransactions
        if (userId != null && userId != "123") return "No transactions found for user $userId."
        if (category != null) {
            val cat = TransactionCategory.fromString(category)
                ?: return "Invalid category: $category."
            txs = txs.filter { it.category == cat }
        }
        if (startDate != null) txs = txs.filter { it.date.toString() >= startDate }
        if (endDate != null) txs = txs.filter { it.date.toString() <= endDate }
        if (txs.isEmpty()) return "No transactions found matching the specified criteria."
        return txs.joinToString("\n") { "${it.date}: ${it.merchant} - $${it.amount} (${it.category})" }
    }

    @Tool
    @LLMDescription("Sums comma-separated double numbers")
    fun sumArray(@LLMDescription("comma-separated") numbers: String): String {
        val sum = numbers.split(",").mapNotNull { it.trim().toDoubleOrNull() }.sum()
        return "Sum: $sum"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val registry = ToolRegistry { tools(TransactionAnalysisTools().asTools()) }
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You answer transaction analytics questions using the provided tools.",
        temperature = 0.0,
        toolRegistry = registry,
    ) {
        installExtraFeatures()
    }
}
