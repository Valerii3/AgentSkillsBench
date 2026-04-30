# Task 05 — Transaction Analytics Agent

## Objective

Build a Koog agent that answers analytics questions over a fixed dataset of personal
transactions ("how much did I spend on …", "what was my biggest …"). The agent must
expose a `getTransactions` tool that filters by `category` and date range, plus a
`sumArray` tool that sums comma-separated numbers.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task05/Agent.kt` exposing:

```kotlin
package koogbench.task05

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

## Tools

Two tools, registered via a `ToolSet`:

1. `getTransactions(userId: String? = null, category: String? = null, startDate: String? = null, endDate: String? = null): String`
   - Tool name: **`getTransactions`** (use the reflective `@Tool` default).
   - All four params are optional/nullable.
   - Filters the static `sampleTransactions` list (provided below).
   - Returns one line per transaction in the form `"<date>: <merchant> - $<amount> (<category>)"`, joined by newlines.
   - For an unknown category, return a string containing the literal `Invalid category`.

2. `sumArray(numbers: String): String`
   - Tool name: **`sumArray`**.
   - Parses comma-separated doubles and returns `"Sum: <total>"`.

## Dataset

You MUST embed exactly these 6 transactions (subset is fine, but include all 6 for the test to work):

```kotlin
data class Transaction(val merchant: String, val amount: Double, val category: TransactionCategory, val date: kotlinx.datetime.LocalDateTime)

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
    Transaction("Starbucks",    5.99,  TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025,5,22,8,30)),
    Transaction("Subway",       12.49, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025,5,19,13,15)),
    Transaction("Olive Garden", 89.50, TransactionCategory.FOOD_AND_DINING, LocalDateTime(2025,5,12,19,15)),
    Transaction("Whole Foods",  89.75, TransactionCategory.GROCERIES,       LocalDateTime(2025,5,20,16,20)),
    Transaction("Aldi",         76.45, TransactionCategory.GROCERIES,       LocalDateTime(2025,5,13,17,30)),
    Transaction("Netflix",      15.99, TransactionCategory.ENTERTAINMENT,   LocalDateTime(2025,5,21,12, 0)),
)
```

## Acceptance criteria

`./gradlew :tasks:05-transaction-analysis:submissionTest` must pass:

- Filter by category — `getTransactions(category = "Food & Dining")` returns 3 lines containing
  `Starbucks`, `Subway`, `Olive Garden`.
- Sum array — `sumArray("5.99, 12.49, 89.50")` returns a string containing `107.98`.
- Unknown category — `getTransactions(category = "Bogus")` returns a string containing `Invalid category`.

## Forbidden

- Calling a real LLM inside the tools.
- Reading transactions from disk or env.
