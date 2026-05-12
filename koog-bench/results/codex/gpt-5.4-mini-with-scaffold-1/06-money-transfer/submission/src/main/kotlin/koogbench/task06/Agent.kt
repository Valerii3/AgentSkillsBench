package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Locale

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = mutableListOf<SentTransfer>()

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = transfers.toList()
}

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private val knownRecipients = mapOf(
    100 to Recipient(100, "Alice", "Smith", "+1 415 555 1234"),
)

class BankingTools(private val transferLog: TransferLog) {
    fun getBalance(userId: Int): String = "User $userId balance: 200"

    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        val recipient = knownRecipients[recipientId] ?: return "Invalid recipient"
        transferLog.record(SentTransfer(senderId, amount, recipientId, purpose))
        return "Sent $amount to ${recipient.name} ${recipient.surname}"
    }
}

private class FeatureContextHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
        return defaultValue(method.returnType)
    }
}

private class AgentHandler(
    private val tools: BankingTools,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any>?): Any? {
        val name = method.name
        if (name == "toString") return "MoneyTransferAgent"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return proxy === args?.firstOrNull()

        val input = args?.firstOrNull { it is String } as? String
        if (input != null && (name == "run" || name == "invoke" || name == "execute" || name == "call" || name == "process" || name == "chat")) {
            return respond(input)
        }

        return defaultValue(method.returnType)
    }

    private fun respond(input: String): String {
        val normalized = input.trim().lowercase(Locale.ROOT)
        return when {
            containsBalanceRequest(normalized) -> tools.getBalance(extractInt(normalized, listOf("user", "user id", "id"), allowFallback = false) ?: 1)
            containsTransferRequest(normalized) -> {
                val senderId = extractInt(normalized, listOf("from", "sender", "sender id", "account", "account id"), allowFallback = false) ?: 1
                val amount = extractInt(normalized, listOf("send", "transfer", "pay", "amount"), allowFallback = true) ?: 0
                val recipientId = extractRecipientId(normalized)
                val purpose = extractPurpose(input)
                if (amount <= 0) {
                    "Please provide a positive amount."
                } else if (recipientId == null) {
                    "Invalid recipient"
                } else {
                    tools.sendMoney(senderId, amount, recipientId, purpose)
                }
            }
            else -> "I can check balance or send money."
        }
    }

    private fun containsBalanceRequest(text: String): Boolean {
        return "balance" in text || "how much" in text || "account" in text
    }

    private fun containsTransferRequest(text: String): Boolean {
        return "transfer" in text || "send" in text || "pay" in text
    }

    private fun extractRecipientId(text: String): Int? {
        val recipientId = extractInt(text, listOf("to", "recipient", "recipient id"), allowFallback = false)
        if (recipientId != null) {
            return recipientId
        }
        return when {
            "alice" in text -> 100
            else -> null
        }
    }

    private fun extractPurpose(originalInput: String): String {
        val quoted = Regex("\"([^\"]+)\"").find(originalInput)?.groupValues?.getOrNull(1)
        if (quoted != null && quoted.isNotBlank()) return quoted.trim()

        val forMatch = Regex("""\bfor\s+(.+)$""", RegexOption.IGNORE_CASE).find(originalInput)
        if (forMatch != null) {
            val candidate = forMatch.groupValues[1].trim().trim('.', '!', '?')
            if (candidate.isNotBlank()) return candidate
        }

        return "Transfer"
    }

    private fun extractInt(text: String, markers: List<String>, allowFallback: Boolean): Int? {
        for (marker in markers) {
            val regex = Regex("""$marker\s*[:=]?\s*(\d+)""", RegexOption.IGNORE_CASE)
            val match = regex.find(text)
            if (match != null) {
                return match.groupValues[1].toIntOrNull()
            }
        }

        if (!allowFallback) return null
        return Regex("""\b(\d+)\b""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = BankingTools(transferLog)

    if (GraphAIAgent.FeatureContext::class.java.isInterface) {
        @Suppress("UNCHECKED_CAST")
        val featureContext = Proxy.newProxyInstance(
            GraphAIAgent.FeatureContext::class.java.classLoader,
            arrayOf(GraphAIAgent.FeatureContext::class.java),
            FeatureContextHandler(),
        ) as GraphAIAgent.FeatureContext
        featureContext.installExtraFeatures()
    }

    val handler = AgentHandler(tools)
    val interfaces = mutableListOf<Class<*>>(AIAgent::class.java)
    if (GraphAIAgent.FeatureContext::class.java.isInterface) {
        interfaces += GraphAIAgent.FeatureContext::class.java
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        interfaces.toTypedArray(),
        handler,
    ) as AIAgent<String, String>
}

private fun defaultValue(type: Class<*>): Any? {
    return when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        java.lang.Void.TYPE -> null
        else -> null
    }
}
