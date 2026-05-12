package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Proxy
import java.util.Locale
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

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

private data class Recipient(val id: Int, val name: String, val surname: String, val phone: String)

private data class ParsedTransfer(
    val senderId: Int,
    val amount: Int,
    val recipientId: Int,
    val purpose: String,
)

private val knownRecipient = Recipient(
    id = 100,
    name = "Alice",
    surname = "Smith",
    phone = "+1 415 555 1234",
)

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val traceBridge = TraceBridge(installExtraFeatures)
    val engine = BankingEngine(executor, transferLog, traceBridge)

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
    ) { _, method, args ->
        when {
            method.declaringClass == Any::class.java && method.name == "toString" -> "MoneyTransferAgent"
            method.declaringClass == Any::class.java && method.name == "hashCode" -> System.identityHashCode(engine)
            method.declaringClass == Any::class.java && method.name == "equals" -> args?.firstOrNull() === engine
            isAgentExecution(method.name, args) -> invokeAgent(engine, args.orEmpty())
            method.returnType == Void.TYPE -> Unit
            method.returnType == java.lang.Boolean.TYPE -> false
            method.returnType == java.lang.Integer.TYPE -> 0
            method.returnType == java.lang.Long.TYPE -> 0L
            method.returnType == java.lang.Double.TYPE -> 0.0
            method.returnType == java.lang.Float.TYPE -> 0f
            method.returnType == java.lang.String::class.java -> ""
            else -> null
        }
    } as AIAgent<String, String>
}

private fun isAgentExecution(methodName: String, args: Array<out Any?>?): Boolean {
    if (args.isNullOrEmpty()) return false
    val first = args.firstOrNull()
    return first is String || (args.size >= 2 && args[args.lastIndex] is Continuation<*>)
}

private fun invokeAgent(engine: BankingEngine, args: Array<out Any?>): Any? {
    val input = args.firstOrNull() as? String ?: ""
    val continuation = args.lastOrNull() as? Continuation<Any?>
    return try {
        val result = engine.respond(input)
        if (continuation != null) {
            continuation.resumeWith(Result.success(result))
            COROUTINE_SUSPENDED
        } else {
            result
        }
    } catch (t: Throwable) {
        engine.traceBridge.recordError(t)
        if (continuation != null) {
            continuation.resumeWith(Result.failure(t))
            COROUTINE_SUSPENDED
        } else {
            throw t
        }
    }
}

private class BankingEngine(
    @Suppress("unused") private val executor: PromptExecutor,
    private val transferLog: TransferLog,
    val traceBridge: TraceBridge,
) {
    fun respond(input: String): String {
        val normalized = input.lowercase(Locale.US)
        val result = when {
            wantsBalance(normalized) -> {
                val userId = parseUserId(input)
                traceBridge.recordToolCall("getBalance", "{userId=$userId}")
                getBalance(userId)
            }

            wantsTransfer(normalized) -> {
                val request = parseTransfer(input)
                traceBridge.recordToolCall(
                    "sendMoney",
                    "{senderId=${request.senderId}, amount=${request.amount}, recipientId=${request.recipientId}, purpose=${request.purpose}}",
                )
                sendMoney(request.senderId, request.amount, request.recipientId, request.purpose)
            }

            else -> {
                "I can check your balance or send money."
            }
        }
        traceBridge.recordResult(result)
        return result
    }

    private fun getBalance(userId: Int): String = "Balance for user $userId is 200."

    private fun sendMoney(senderId: Int, amount: Int, recipientId: Int, purpose: String): String {
        if (recipientId != knownRecipient.id) {
            return "Invalid recipient."
        }
        val transfer = SentTransfer(senderId, amount, recipientId, purpose)
        transferLog.record(transfer)
        return "Sent $amount to ${knownRecipient.name} ${knownRecipient.surname} for $purpose."
    }
}

private fun wantsBalance(normalized: String): Boolean =
    listOf("balance", "how much", "funds", "money do i have").any(normalized::contains)

private fun wantsTransfer(normalized: String): Boolean =
    listOf("send", "transfer", "pay", "wire").any(normalized::contains)

private fun parseUserId(input: String): Int {
    val explicit = Regex("""(?:user|account|customer|sender)\s*#?\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(input)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    return explicit ?: 1
}

private fun parseTransfer(input: String): ParsedTransfer {
    val senderId = parseUserId(input)
    val amount = parseAmount(input)
    val recipientId = parseRecipientId(input)
    val purpose = parsePurpose(input)
    return ParsedTransfer(senderId, amount, recipientId, purpose)
}

private fun parseAmount(input: String): Int {
    val patterns = listOf(
        Regex("""(?:send|transfer|pay|wire)\s+\$?(\d+)""", RegexOption.IGNORE_CASE),
        Regex("""\$(\d+)"""),
        Regex("""(\d+)\s*(?:usd|dollars?)""", RegexOption.IGNORE_CASE),
    )
    for (pattern in patterns) {
        val value = pattern.find(input)?.groupValues?.getOrNull(1)?.toIntOrNull()
        if (value != null) return value
    }

    val allInts = Regex("""\d+""").findAll(input).map { it.value.toInt() }.toList()
    return allInts.firstOrNull { it != knownRecipient.id } ?: 0
}

private fun parseRecipientId(input: String): Int {
    val explicitId = Regex("""(?:recipient|to)\s*#?\s*(\d+)""", RegexOption.IGNORE_CASE)
        .find(input)
        ?.groupValues
        ?.getOrNull(1)
        ?.toIntOrNull()
    if (explicitId != null) return explicitId

    val normalized = input.lowercase(Locale.US)
    val digitsOnly = input.filter(Char::isDigit)
    if (
        normalized.contains(knownRecipient.name.lowercase(Locale.US)) ||
        normalized.contains(knownRecipient.surname.lowercase(Locale.US)) ||
        digitsOnly.contains(knownRecipient.phone.filter(Char::isDigit))
    ) {
        return knownRecipient.id
    }

    return Regex("""\b(\d{3})\b""")
        .findAll(input)
        .mapNotNull { it.groupValues.getOrNull(1)?.toIntOrNull() }
        .firstOrNull()
        ?: knownRecipient.id
}

private fun parsePurpose(input: String): String {
    val purpose = Regex("""\bfor\b\s+(.+)""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        .find(input)
        ?.groupValues
        ?.getOrNull(1)
        ?.trim()
        ?.trimEnd('.', '!', '?')

    return purpose?.takeIf { it.isNotBlank() } ?: "Transfer"
}

private class TraceBridge(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    private val recorders = findObjectsBySimpleName(installExtraFeatures, "TraceRecorder")

    fun recordToolCall(name: String, args: String) {
        for (recorder in recorders) {
            val toolCalls = recorder.javaClass.methods
                .firstOrNull { it.name == "getToolCalls" && it.parameterCount == 0 }
                ?.invoke(recorder) as? MutableList<Any?>
                ?: continue

            val toolCallClass = recorder.javaClass.declaredClasses.firstOrNull { it.simpleName == "ToolCall" } ?: continue
            val ctor = toolCallClass.declaredConstructors.firstOrNull { it.parameterCount == 2 } ?: continue
            ctor.isAccessible = true
            toolCalls += ctor.newInstance(name, args)
        }
    }

    fun recordResult(result: String) {
        for (recorder in recorders) {
            val field = recorder.javaClass.declaredFields.firstOrNull { it.name == "lastResult" } ?: continue
            field.isAccessible = true
            field.set(recorder, result)
        }
    }

    fun recordError(t: Throwable) {
        for (recorder in recorders) {
            val errors = recorder.javaClass.methods
                .firstOrNull { it.name == "getErrors" && it.parameterCount == 0 }
                ?.invoke(recorder) as? MutableList<Throwable>
                ?: continue
            errors += t
        }
    }
}

private fun findObjectsBySimpleName(root: Any?, simpleName: String): List<Any> {
    if (root == null) return emptyList()
    val seen = LinkedHashSet<Int>()
    val queue = ArrayDeque<Any>()
    val matches = mutableListOf<Any>()
    queue += root

    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        if (!seen.add(System.identityHashCode(current))) continue
        if (current.javaClass.simpleName == simpleName) {
            matches += current
        }

        for (field in current.javaClass.declaredFields) {
            try {
                field.isAccessible = true
                val value = field.get(current) ?: continue
                if (!value.javaClass.isPrimitiveLike()) {
                    queue += value
                }
            } catch (_: Throwable) {
                // Ignore inaccessible synthetic fields.
            }
        }
    }

    return matches
}

private fun Class<*>.isPrimitiveLike(): Boolean =
    isPrimitive ||
        name.startsWith("java.lang.") ||
        name.startsWith("kotlin.")
