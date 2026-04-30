# Task 06 — Money Transfer Agent

## Objective

Build a Koog banking agent that can list contacts, look up balances/exchange rates,
and transfer money. The transfer must be **non-interactive** (no `readln`, no console
prompts) — when called, it records the transfer and returns immediately.

## Required entry point

Create `submission/src/main/kotlin/koogbench/task06/Agent.kt` exposing:

```kotlin
package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    fun record(t: SentTransfer)
    fun all(): List<SentTransfer>
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String>
```

## Tools (all reflective `@Tool` methods on a single `MoneyTransferTools : ToolSet`)

| name             | params                                                                  | behavior                                                                            |
|------------------|-------------------------------------------------------------------------|-------------------------------------------------------------------------------------|
| `getContacts`    | `userId: Int`                                                           | Returns `id: name surname (phone)` lines, one per contact, joined by `\n`.          |
| `getBalance`     | `userId: Int`                                                           | Returns `"Balance: 200.0 EUR"`.                                                     |
| `getDefaultCurrency` | `userId: Int`                                                       | Returns `"EUR"`.                                                                    |
| `getExchangeRate`| `from: String, to: String`                                              | Returns hardcoded rates (see solution); unknown pair → `"No information"`.          |
| `sendMoney`      | `senderId: Int, amount: Int, recipientId: Int, purpose: String`         | If recipientId not in contacts → `"Invalid recipient."`. Otherwise call `transferLog.record(...)` and return `"Money was sent."`. |

Contacts (must be embedded as a `val contactList`):

```kotlin
Contact(100, "Alice",   "Smith",    "+1 415 555 1234")
Contact(101, "Bob",     "Johnson",  "+49 151 23456789")
Contact(102, "Charlie", "Williams", "+36 20 123 4567")
Contact(103, "Daniel",  "Anderson", "+46 70 123 45 67")
Contact(104, "Daniel",  "Garcia",   "+34 612 345 678")
```

## Acceptance criteria

`./gradlew :tasks:06-money-transfer:submissionTest` must pass:

- **`send_money_to_alice`** — agent calls `sendMoney(senderId=123, amount=50, recipientId=100, purpose=...)`. `transferLog.all()` contains exactly one entry with those fields.
- **`get_balance`** — agent calls `getBalance(123)` and returns a string containing `200`.
- **`invalid_recipient`** — agent calls `sendMoney` with a non-existent recipient ID and returns a string containing `Invalid recipient`.

## Forbidden

- `readln`, `print`/`println` for confirmation prompts. The agent must complete without
  any console interaction.
