package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.datetime.LocalDate
import kotlinx.datetime.LocalDateTime

data class Transaction(
    val merchant: String,
    val amount: Double,
    val category: TransactionCategory,
    val date: LocalDateTime,
)

enum class TransactionCategory(val title: String) {
    FOOD_AND_DINING("Food & Dining"),
    GROCERIES("Groceries"),
    SHOPPING("Shopping"),
    ENTERTAINMENT("Entertainment");

    companion object {
        fun fromString(v: String) = entries.find { it.title == v }
    }
}

val sampleTransactions = listOf(
    Transaction("Starbucks", 5.99, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 22, 8, 30)),
    Transaction("Subway", 12.49, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 19, 13, 15)),
    Transaction("Olive Garden", 89.50, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025, 5, 12, 19, 15)),
    Transaction("Whole Foods", 89.75, TransactionCategory.GROCERIES, LocalDateTime(2025, 5, 20, 16, 20)),
    Transaction("Aldi", 76.45, TransactionCategory.GROCERIES, LocalDateTime(2025, 5, 13, 17, 30)),
    Transaction("Netflix", 15.99, TransactionCategory.ENTERTAINMENT, LocalDateTime(2025, 5, 21, 12, 0)),
)

@LLMDescription("Tools for transaction analytics")
class TransactionTools : ToolSet {
    @Tool
    @LLMDescription("Returns transactions filtered by category and date range")
    fun getTransactions(
        @LLMDescription("User id") userId: String? = null,
        @LLMDescription("Category title") category: String? = null,
        @LLMDescription("Start date (YYYY-MM-DD or ISO datetime)") startDate: String? = null,
        @LLMDescription("End date (YYYY-MM-DD or ISO datetime)") endDate: String? = null,
    ): String {
        val categoryFilter = category?.let { TransactionCategory.fromString(it) }
        if (category != null && categoryFilter == null) {
            return "Invalid category: $category"
        }

        val start = startDate?.let { parseDateBoundary(it, true) }
        val end = endDate?.let { parseDateBoundary(it, false) }

        val results = sampleTransactions.filter { tx ->
            val okCategory = categoryFilter?.let { tx.category == it } ?: true
            val okStart = start?.let { tx.date >= it } ?: true
            val okEnd = end?.let { tx.date <= it } ?: true
            okCategory && okStart && okEnd
        }

        return results.joinToString("\n") { tx ->
            "${tx.date}: ${tx.merchant} - $${"%.2f".format(tx.amount)} (${tx.category.title})"
        }
    }

    @Tool
    @LLMDescription("Sums a comma-separated list of numbers")
    fun sumArray(@LLMDescription("Comma-separated numbers") numbers: String): String {
        val total = numbers
            .split(",")
            .mapNotNull { it.trim().takeIf { v -> v.isNotEmpty() }?.toDoubleOrNull() }
            .sum()
        return "Sum: ${"%.2f".format(total)}"
    }

    private fun parseDateBoundary(value: String, isStart: Boolean): LocalDateTime {
        return if (value.contains("T") || value.contains(":")) {
            LocalDateTime.parse(value)
        } else {
            val date = LocalDate.parse(value)
            if (isStart) date.atTime(0, 0, 0, 0) else date.atTime(23, 59, 59, 999_999_999)
        }
    }
}

private val analyticsStrategy = strategy<String, String>("transaction-analytics") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendResults)
    edge((sendResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(TransactionTools().asTools()) }
    val cfg = AIAgentConfig(
        prompt = prompt("transactions") {
            system(
                "You are a transaction analytics assistant. " +
                    "Use the tools to fetch transactions and compute sums. " +
                    "Never fabricate transactions.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )
    return AIAgent(
        promptExecutor = executor,
        strategy = analyticsStrategy,
        agentConfig = cfg,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
