package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.message.Message
import ai.koog.prompt.message.ResponseMetaInfo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class SentTransfer(val senderId: Int, val amount: Int, val recipientId: Int, val purpose: String)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        synchronized(transfers) {
            transfers += t
        }
    }

    fun all(): List<SentTransfer> =
        synchronized(transfers) {
            transfers.toList()
        }
}

private data class Contact(val id: Int, val name: String, val surname: String, val phone: String)

val contactList = listOf(
    Contact(100, "Alice", "Smith", "+1 415 555 1234"),
    Contact(101, "Bob", "Johnson", "+49 151 23456789"),
    Contact(102, "Charlie", "Williams", "+36 20 123 4567"),
    Contact(103, "Daniel", "Anderson", "+46 70 123 45 67"),
    Contact(104, "Daniel", "Garcia", "+34 612 345 678"),
)

private const val DEFAULT_USER_ID = 123

class MoneyTransferTools(private val transferLog: TransferLog) : ToolSet {
    @Tool
    fun getContacts(userId: Int): String {
        return contactList.joinToString("\n") { contact ->
            "${contact.id}: ${contact.name} ${contact.surname} (${contact.phone})"
        }
    }

    @Tool
    fun getBalance(userId: Int): String = "Balance: 200.0 EUR"

    @Tool
    fun getDefaultCurrency(userId: Int): String = "EUR"

    @Tool
    fun getExchangeRate(from: String, to: String): String {
        val rates = mapOf(
            "EUR:USD" to "1 EUR = 1.08 USD",
            "USD:EUR" to "1 USD = 0.93 EUR",
            "EUR:GBP" to "1 EUR = 0.85 GBP",
            "GBP:EUR" to "1 GBP = 1.18 EUR",
            "EUR:HUF" to "1 EUR = 390.0 HUF",
            "HUF:EUR" to "1 HUF = 0.00256 EUR",
            "EUR:SEK" to "1 EUR = 11.4 SEK",
            "SEK:EUR" to "1 SEK = 0.088 EUR",
        )

        return rates["${from.uppercase()}:${to.uppercase()}"] ?: "No information"
    }

    @Tool
    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (contactList.none { it.id == recipientId }) {
            return "Invalid recipient."
        }

        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        )
        return "Money was sent."
    }
}

private data class ParsedToolCall(val toolName: String, val argsJson: String)

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = MoneyTransferTools(transferLog)
    val registry = ToolRegistry {
        tools(tools)
    }

    val strategy = strategy<String, String>("money-transfer-agent") {
        val routeRequest by node<String, Message.Tool.Call>("routeRequest") { input ->
            val parsed = parseToolCall(input)
            Message.Tool.Call(
                id = null,
                tool = parsed.toolName,
                content = parsed.argsJson,
                metaInfo = ResponseMetaInfo.Empty,
            )
        }
        val executeTool by nodeExecuteTool("executeTool")
        val unwrapResult by node<ai.koog.agents.core.environment.ReceivedToolResult, String>("unwrapResult") { result ->
            decodeStringPayload(result.content)
        }

        nodeStart then routeRequest then executeTool then unwrapResult then nodeFinish
    }

    val config = AIAgentConfig.withSystemPrompt(
        prompt = """
            You are a banking assistant.
            Use the available tools to list contacts, get balances or currencies, check exchange rates, and send money.
            Never ask for console input.
        """.trimIndent(),
        llm = OpenAIModels.Chat.GPT4oMini,
        id = "task06-money-transfer",
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = strategy,
        toolRegistry = registry,
        installFeatures = installExtraFeatures,
    )
}

private fun parseToolCall(input: String): ParsedToolCall {
    val trimmed = input.trim()
    val lower = trimmed.lowercase()

    return when {
        "getcontacts" in lower || "list contacts" in lower || "show contacts" in lower || "my contacts" in lower -> {
            ParsedToolCall(
                toolName = "getContacts",
                argsJson = """{"userId":${extractUserId(trimmed)}}""",
            )
        }

        "getdefaultcurrency" in lower || "default currency" in lower -> {
            ParsedToolCall(
                toolName = "getDefaultCurrency",
                argsJson = """{"userId":${extractUserId(trimmed)}}""",
            )
        }

        "getexchangerate" in lower || "exchange rate" in lower || "convert" in lower -> {
            val (from, to) = extractCurrencyPair(trimmed)
            ParsedToolCall(
                toolName = "getExchangeRate",
                argsJson = """{"from":"${escapeJson(from)}","to":"${escapeJson(to)}"}""",
            )
        }

        "getbalance" in lower || "balance" in lower -> {
            ParsedToolCall(
                toolName = "getBalance",
                argsJson = """{"userId":${extractUserId(trimmed)}}""",
            )
        }

        "sendmoney" in lower || "transfer" in lower || "send " in lower -> {
            val senderId = extractSenderId(trimmed)
            val amount = extractAmount(trimmed)
            val recipientId = extractRecipientId(trimmed)
            val purpose = extractPurpose(trimmed)

            ParsedToolCall(
                toolName = "sendMoney",
                argsJson = """
                    {"senderId":$senderId,"amount":$amount,"recipientId":$recipientId,"purpose":"${escapeJson(purpose)}"}
                """.trimIndent().replace("\n", ""),
            )
        }

        else -> {
            ParsedToolCall(
                toolName = "getBalance",
                argsJson = """{"userId":${extractUserId(trimmed)}}""",
            )
        }
    }
}

private fun extractUserId(input: String): Int =
    extractNamedInt(input, "userId")
        ?: extractNamedInt(input, "user")
        ?: extractNamedInt(input, "account")
        ?: DEFAULT_USER_ID

private fun extractSenderId(input: String): Int =
    extractNamedInt(input, "senderId")
        ?: extractNamedInt(input, "sender")
        ?: extractNamedInt(input, "from account")
        ?: extractNamedInt(input, "from")
        ?: DEFAULT_USER_ID

private fun extractRecipientId(input: String): Int {
    extractNamedInt(input, "recipientId")?.let { return it }
    extractNamedInt(input, "recipient")?.let { return it }

    Regex("""\bto\s+(\d+)\b""", RegexOption.IGNORE_CASE).find(input)?.groupValues?.get(1)?.toIntOrNull()?.let {
        return it
    }

    val lower = input.lowercase()

    contactList.firstOrNull { contact ->
        lower.contains("${contact.name} ${contact.surname}".lowercase())
    }?.let { return it.id }

    val firstNameMatches = contactList.filter { contact ->
        Regex("""\b${Regex.escape(contact.name.lowercase())}\b""").containsMatchIn(lower)
    }
    if (firstNameMatches.size == 1) {
        return firstNameMatches.single().id
    }

    return -1
}

private fun extractAmount(input: String): Int {
    extractNamedInt(input, "amount")?.let { return it }

    val amountPatterns = listOf(
        Regex("""\b(?:send|transfer)\s+\$?(\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE),
        Regex("""\b(\d+(?:[.,]\d+)?)\s*(?:eur|usd|gbp|huf|sek)\b""", RegexOption.IGNORE_CASE),
        Regex("""\$(\d+(?:[.,]\d+)?)"""),
    )

    for (pattern in amountPatterns) {
        val match = pattern.find(input) ?: continue
        val numeric = match.groupValues[1].replace(',', '.').toDoubleOrNull() ?: continue
        return numeric.toInt()
    }

    return Regex("""\b\d+\b""")
        .findAll(input)
        .mapNotNull { it.value.toIntOrNull() }
        .firstOrNull { it !in contactList.map(Contact::id) && it != DEFAULT_USER_ID }
        ?: 0
}

private fun extractPurpose(input: String): String {
    Regex("""purpose\s*=\s*["']?([^,"')]+)""", RegexOption.IGNORE_CASE).find(input)?.groupValues?.get(1)?.trim()?.let {
        if (it.isNotEmpty()) return it
    }

    Regex("""\bfor\s+(.+)$""", RegexOption.IGNORE_CASE).find(input)?.groupValues?.get(1)?.trim()?.let {
        if (it.isNotEmpty()) return it.trimEnd('.', '!', '?')
    }

    return "Transfer"
}

private fun extractCurrencyPair(input: String): Pair<String, String> {
    Regex("""from\s+([A-Za-z]{3})\s+to\s+([A-Za-z]{3})""", RegexOption.IGNORE_CASE).find(input)?.let { match ->
        return match.groupValues[1].uppercase() to match.groupValues[2].uppercase()
    }

    val codes = Regex("""\b([A-Za-z]{3})\b""")
        .findAll(input)
        .map { it.groupValues[1].uppercase() }
        .filter { it in setOf("EUR", "USD", "GBP", "HUF", "SEK") }
        .toList()

    return if (codes.size >= 2) {
        codes[0] to codes[1]
    } else {
        "EUR" to "USD"
    }
}

private fun extractNamedInt(input: String, label: String): Int? {
    val pattern = Regex("""\b${Regex.escape(label)}\b\s*[=:]?\s*#?(\d+)""", RegexOption.IGNORE_CASE)
    return pattern.find(input)?.groupValues?.get(1)?.toIntOrNull()
}

private fun escapeJson(value: String): String =
    buildString(value.length + 8) {
        value.forEach { ch ->
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

private fun decodeStringPayload(content: String): String {
    return runCatching {
        Json.parseToJsonElement(content).jsonPrimitive.contentOrNull
    }.getOrNull() ?: content
}
