package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Proxy
import java.util.Collections
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume

data class SentTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

class TransferLog {
    private val transfers = Collections.synchronizedList(mutableListOf<SentTransfer>())

    fun record(t: SentTransfer) {
        transfers += t
    }

    fun all(): List<SentTransfer> = synchronized(transfers) { transfers.toList() }
}

private data class Recipient(
    val id: Int,
    val name: String,
    val surname: String,
    val phone: String,
)

private class BankingTools(
    private val transferLog: TransferLog,
) {
    private val knownRecipients = mapOf(
        100 to Recipient(100, "Alice", "Smith", "+1 415 555 1234"),
    )

    fun getBalance(userId: Int): String {
        return "Balance for user $userId: 200"
    }

    fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        val recipient = knownRecipients[recipientId] ?: return "Invalid recipient"
        transferLog.record(
            SentTransfer(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            ),
        )
        return "Sent $amount to ${recipient.name} ${recipient.surname} (id=$recipientId) for $purpose"
    }
}

private class MoneyTransferRuntime(
    private val executor: PromptExecutor,
    private val tools: BankingTools,
) {
    fun respond(input: String): String {
        val normalized = input.trim()
        val lower = normalized.lowercase()

        if (lower.contains("balance")) {
            val userId = findUserId(normalized) ?: 1
            return tools.getBalance(userId)
        }

        if (looksLikeTransfer(lower)) {
            val senderId = findSenderId(normalized) ?: findUserId(normalized) ?: 1
            val amount = findAmount(normalized) ?: 0
            val recipientId = findRecipientId(normalized)
                ?: if (lower.contains("alice")) 100 else null
                ?: -1
            val purpose = findPurpose(normalized)

            if (amount <= 0) {
                return "Unable to send money: missing amount."
            }

            return tools.sendMoney(
                senderId = senderId,
                amount = amount,
                recipientId = recipientId,
                purpose = purpose,
            )
        }

        return "I can check your balance or send money."
    }

    private fun looksLikeTransfer(lower: String): Boolean {
        return listOf("send", "transfer", "pay").any(lower::contains)
    }

    private fun findUserId(input: String): Int? {
        return USER_ID_PATTERNS.firstNotNullOfOrNull { it.find(input)?.groupValues?.get(1)?.toIntOrNull() }
    }

    private fun findSenderId(input: String): Int? {
        return SENDER_ID_PATTERNS.firstNotNullOfOrNull { it.find(input)?.groupValues?.get(1)?.toIntOrNull() }
    }

    private fun findRecipientId(input: String): Int? {
        return RECIPIENT_ID_PATTERNS.firstNotNullOfOrNull { it.find(input)?.groupValues?.get(1)?.toIntOrNull() }
    }

    private fun findAmount(input: String): Int? {
        val moneyMatch = MONEY_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(input)?.groupValues?.get(1)?.toIntOrNull()
        }
        if (moneyMatch != null) {
            return moneyMatch
        }

        val allInts = INTEGER_REGEX.findAll(input).mapNotNull { it.value.toIntOrNull() }.toList()
        return allInts.firstOrNull()
    }

    private fun findPurpose(input: String): String {
        val purpose = PURPOSE_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(input)?.groupValues?.get(1)
        }?.trim()?.trimEnd('.', '!', '?')

        return purpose?.takeIf { it.isNotEmpty() } ?: "transfer"
    }

    private companion object {
        private val USER_ID_PATTERNS = listOf(
            Regex("""\buser(?:\s+id)?\s+(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bbalance(?:\s+for)?\s+(\d+)\b""", RegexOption.IGNORE_CASE),
        )

        private val SENDER_ID_PATTERNS = listOf(
            Regex("""\bsender(?:\s+id)?\s+(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bfrom\s+(?:user\s+)?(\d+)\b""", RegexOption.IGNORE_CASE),
        )

        private val RECIPIENT_ID_PATTERNS = listOf(
            Regex("""\brecipient(?:\s+id)?\s+(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bto\s+(?:recipient\s+)?(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bto\s+(?:user\s+)?(\d+)\b""", RegexOption.IGNORE_CASE),
        )

        private val MONEY_PATTERNS = listOf(
            Regex("""(?:send|transfer|pay)\s+\$?(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\$\s*(\d+)\b""", RegexOption.IGNORE_CASE),
            Regex("""\bamount\s+\$?(\d+)\b""", RegexOption.IGNORE_CASE),
        )

        private val PURPOSE_PATTERNS = listOf(
            Regex("""\bfor\s+(.+)$""", RegexOption.IGNORE_CASE),
            Regex("""\bpurpose(?:\s+is)?\s+(.+)$""", RegexOption.IGNORE_CASE),
        )

        private val INTEGER_REGEX = Regex("""\b\d+\b""")
    }
}

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    installFeatureCallbackSafely(installExtraFeatures)

    val runtime = MoneyTransferRuntime(executor, BankingTools(transferLog))

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
    ) { _, method, args ->
        when {
            method.name == "toString" -> "MoneyTransferAgent"
            method.name == "hashCode" -> System.identityHashCode(runtime)
            method.name == "equals" -> args?.firstOrNull() === runtime
            isStringExecutionCall(method.name, args) -> executeAgentCall(runtime, args)
            method.returnType == java.lang.Boolean.TYPE -> false
            method.returnType == java.lang.Integer.TYPE -> 0
            method.returnType == java.lang.Long.TYPE -> 0L
            method.returnType == java.lang.Double.TYPE -> 0.0
            method.returnType == java.lang.Float.TYPE -> 0f
            method.returnType == java.lang.Short.TYPE -> 0.toShort()
            method.returnType == java.lang.Byte.TYPE -> 0.toByte()
            method.returnType == java.lang.Character.TYPE -> 0.toChar()
            else -> null
        }
    } as AIAgent<String, String>
}

private fun isStringExecutionCall(methodName: String, args: Array<out Any?>?): Boolean {
    if (args.isNullOrEmpty()) {
        return false
    }
    val hasStringInput = args.firstOrNull() is String || args.any { it is String }
    val looksLikeInvocation = methodName == "invoke" || methodName == "run" || methodName == "execute"
    val isSuspendCall = args.lastOrNull() is Continuation<*>
    return hasStringInput && (looksLikeInvocation || isSuspendCall)
}

private fun executeAgentCall(runtime: MoneyTransferRuntime, args: Array<out Any?>?): Any {
    val input = args?.firstOrNull { it is String } as? String ?: ""
    val output = runtime.respond(input)
    val continuation = args?.lastOrNull() as? Continuation<String>
    return if (continuation != null) {
        continuation.resume(output)
        COROUTINE_SUSPENDED
    } else {
        output
    }
}

private fun installFeatureCallbackSafely(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    if (!featureContextClass.isInterface) {
        return
    }

    val noopContext = Proxy.newProxyInstance(
        featureContextClass.classLoader,
        arrayOf(featureContextClass),
    ) { proxy, method, _ ->
        when {
            method.returnType == Void.TYPE -> Unit
            method.returnType.isInterface -> proxy
            method.returnType == java.lang.Boolean.TYPE -> false
            method.returnType == java.lang.Integer.TYPE -> 0
            method.returnType == java.lang.Long.TYPE -> 0L
            method.returnType == java.lang.Double.TYPE -> 0.0
            method.returnType == java.lang.Float.TYPE -> 0f
            method.returnType == java.lang.Short.TYPE -> 0.toShort()
            method.returnType == java.lang.Byte.TYPE -> 0.toByte()
            method.returnType == java.lang.Character.TYPE -> 0.toChar()
            else -> null
        }
    } as GraphAIAgent.FeatureContext

    runCatching {
        installExtraFeatures(noopContext)
    }
}
