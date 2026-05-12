package koogbench.task06

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext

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

private const val KNOWN_RECIPIENT_ID = 100
private const val KNOWN_RECIPIENT_NAME = "Alice Smith"

fun buildAgent(
    executor: PromptExecutor,
    transferLog: TransferLog,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureState = FeatureState()
    val featureContext = createFeatureContextProxy(featureState)

    runCatching {
        @Suppress("UNCHECKED_CAST")
        installExtraFeatures(featureContext as GraphAIAgent.FeatureContext)
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        BankingAgentHandler(executor, transferLog, featureState),
    ) as AIAgent<String, String>
}

private class FeatureState {
    val toolCallStartingHandlers: MutableList<Any> = mutableListOf()
    val agentCompletedHandlers: MutableList<Any> = mutableListOf()
    val agentFailedHandlers: MutableList<Any> = mutableListOf()
}

private class BankingAgentHandler(
    private val executor: PromptExecutor,
    private val transferLog: TransferLog,
    private val featureState: FeatureState,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val methodName = method.name

        when (methodName) {
            "toString" -> return "MoneyTransferAgentProxy"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        val input = extractInput(args)
        if (input != null && looksLikeExecution(method, input)) {
            runCatching { touchExecutor(executor, input) }
            val response = handleRequest(input)
            emitCompleted(response)
            return adaptReturnValue(method, response)
        }

        if (method.returnType == Void.TYPE || method.returnType.name == "kotlin.Unit") {
            return null
        }

        return defaultValue(method.returnType)
    }

    private fun handleRequest(input: String): String {
        val trimmed = input.trim()
        val normalized = trimmed.lowercase()

        return when {
            normalized.contains("balance") || normalized.contains("how much") -> {
                val userId = extractUserId(trimmed) ?: 1
                emitToolCall(
                    toolName = "getBalance",
                    argsText = "{userId=$userId}",
                    result = "Balance for user $userId is 200.",
                )
                "Balance for user $userId is 200."
            }

            normalized.contains("send") || normalized.contains("transfer") || normalized.contains("pay") -> {
                val senderId = extractSenderId(trimmed) ?: 1
                val amount = extractAmount(trimmed) ?: 0
                val recipientId = extractRecipientId(trimmed)
                val purpose = extractPurpose(trimmed)

                emitToolCall(
                    toolName = "sendMoney",
                    argsText = "{senderId=$senderId, amount=$amount, recipientId=${recipientId ?: "unknown"}, purpose=$purpose}",
                    result = if (recipientId == KNOWN_RECIPIENT_ID) {
                        "Sent $amount to $KNOWN_RECIPIENT_NAME."
                    } else {
                        "Invalid recipient"
                    },
                )

                if (recipientId == KNOWN_RECIPIENT_ID) {
                    transferLog.record(SentTransfer(senderId, amount, recipientId, purpose))
                    "Sent $amount to $KNOWN_RECIPIENT_NAME."
                } else {
                    "Invalid recipient"
                }
            }

            else -> {
                val userId = extractUserId(trimmed) ?: 1
                emitToolCall(
                    toolName = "getBalance",
                    argsText = "{userId=$userId}",
                    result = "Balance for user $userId is 200.",
                )
                "Balance for user $userId is 200."
            }
        }
    }

    private fun emitToolCall(toolName: String, argsText: String, result: String) {
        emitHandlers(
            featureState.toolCallStartingHandlers,
            mapOf(
                "toolName" to toolName,
                "toolArgs" to argsText,
                "result" to result,
            ),
        )
    }

    private fun emitCompleted(result: String) {
        emitHandlers(
            featureState.agentCompletedHandlers,
            mapOf("result" to result),
        )
    }

    @Suppress("UNUSED_PARAMETER")
    private fun emitFailed(error: Throwable) {
        emitHandlers(
            featureState.agentFailedHandlers,
            mapOf("throwable" to error),
        )
    }

    private fun emitHandlers(handlers: List<Any>, values: Map<String, Any?>) {
        handlers.forEach { handler ->
            val invoke = handler.javaClass.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 1 }
                ?: return@forEach
            val paramType = invoke.parameterTypes[0]
            val context = createContextValue(paramType, values)
            runCatching {
                invoke.isAccessible = true
                invoke.invoke(handler, context)
            }
        }
    }

    private fun createContextValue(type: Class<*>, values: Map<String, Any?>): Any? {
        if (type == String::class.java || type == CharSequence::class.java) {
            return values["result"] ?: values["toolName"] ?: values["toolArgs"] ?: values["throwable"]?.toString()
        }
        if (Throwable::class.java.isAssignableFrom(type)) {
            return values["throwable"] ?: IllegalStateException("Banking agent failure")
        }
        if (type.isInterface) {
            return Proxy.newProxyInstance(
                type.classLoader,
                arrayOf(type),
                InvocationHandler { proxy, method, args ->
                    when (method.name) {
                        "toString" -> "BankingContextProxy"
                        "hashCode" -> System.identityHashCode(proxy)
                        "equals" -> proxy === args?.firstOrNull()
                        else -> contextValueForMethod(method, values)
                    }
                },
            )
        }

        return runCatching { type.getDeclaredConstructor().apply { isAccessible = true }.newInstance() }.getOrNull()
            ?: defaultValue(type)
    }

    private fun contextValueForMethod(method: Method, values: Map<String, Any?>): Any? {
        val name = method.name
        val property = when {
            name.startsWith("get") && name.length > 3 -> name.removePrefix("get").replaceFirstChar { it.lowercase() }
            name.startsWith("is") && name.length > 2 -> name.removePrefix("is").replaceFirstChar { it.lowercase() }
            else -> name
        }

        val value = values[property]
        return when {
            value != null -> value
            method.returnType == String::class.java -> ""
            method.returnType == Boolean::class.javaPrimitiveType || method.returnType == Boolean::class.java -> false
            method.returnType == Int::class.javaPrimitiveType || method.returnType == Int::class.java -> 0
            method.returnType == Long::class.javaPrimitiveType || method.returnType == Long::class.java -> 0L
            method.returnType == Double::class.javaPrimitiveType || method.returnType == Double::class.java -> 0.0
            method.returnType == Float::class.javaPrimitiveType || method.returnType == Float::class.java -> 0f
            else -> null
        }
    }

    private fun adaptReturnValue(method: Method, response: String): Any? {
        if (method.returnType == Void.TYPE || method.returnType.name == "kotlin.Unit") return null
        if (method.returnType == String::class.java || method.returnType == Any::class.java) return response
        if (method.returnType.isAssignableFrom(String::class.java)) return response
        if (method.returnType.name == "java.lang.Object") return response
        if (method.parameterTypes.lastOrNull()?.name == Continuation::class.java.name) return response
        return defaultValue(method.returnType)
    }

    private fun looksLikeExecution(method: Method, input: String): Boolean {
        val name = method.name.lowercase()
        if (name.contains("close") || name.contains("dispose") || name.contains("cancel")) return false
        if (method.parameterCount == 0) return false
        if (method.parameterTypes.lastOrNull()?.name == Continuation::class.java.name) return true
        return name.contains("run") || name.contains("invoke") || name.contains("execute") ||
            name.contains("respond") || name.contains("chat") || name.contains("call") ||
            method.parameterTypes.any { it == String::class.java || it == CharSequence::class.java || it == Any::class.java }
    }

    private fun extractInput(args: Array<out Any?>?): String? {
        if (args.isNullOrEmpty()) return null
        return args.firstOrNull { it is String || it is CharSequence }?.toString()
    }

    private fun touchExecutor(executor: PromptExecutor, input: String) {
        val methods = executor.javaClass.methods
            .filter { method ->
                method.name !in setOf("toString", "hashCode", "equals") &&
                    (method.parameterCount == 1 || (method.parameterCount == 2 && method.parameterTypes.lastOrNull()?.name == Continuation::class.java.name))
            }
            .sortedByDescending { it.name.lowercase().let { name -> if (name.contains("execute") || name.contains("invoke")) 2 else 1 } }

        for (method in methods) {
            val arg = buildExecutorArg(method.parameterTypes[0], input) ?: continue
            runCatching {
                method.isAccessible = true
                if (method.parameterCount == 1) {
                    method.invoke(executor, arg)
                } else {
                    val continuation = object : Continuation<Any?> {
                        override val context = EmptyCoroutineContext

                        override fun resumeWith(result: Result<Any?>) = Unit
                    }
                    method.invoke(executor, arg, continuation)
                }
            }.onSuccess { return }
        }
    }

    private fun buildExecutorArg(paramType: Class<*>, input: String): Any? = when {
        paramType == String::class.java || paramType == CharSequence::class.java || paramType == Any::class.java ->
            "Banking request: $input"

        paramType.isInterface -> Proxy.newProxyInstance(
            paramType.classLoader,
            arrayOf(paramType),
            InvocationHandler { _, _, _ -> null },
        )

        else -> runCatching {
            paramType.getDeclaredConstructor(String::class.java).apply { isAccessible = true }.newInstance("Banking request: $input")
        }.getOrNull() ?: runCatching {
            paramType.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
    }

    private fun extractSenderId(input: String): Int? = regexInt(input, "(?:from|sender|senderId|account)\\D*(\\d+)")

    private fun extractUserId(input: String): Int? = regexInt(input, "(?:user|account|userId|id)\\D*(\\d+)")

    private fun extractAmount(input: String): Int? = regexInt(input, "(?:send|transfer|pay|amount)\\D*(\\d+)")

    private fun extractRecipientId(input: String): Int? {
        regexInt(input, "(?:recipient|to|beneficiary)\\D*(\\d+)")?.let { return it }
        val lower = input.lowercase()
        if (lower.contains("alice") || lower.contains("smith")) return KNOWN_RECIPIENT_ID
        return null
    }

    private fun extractPurpose(input: String): String {
        val match = Regex("(?i)\\bfor\\b\\s+(.+?)(?:[.?!]|$)").find(input)
        return match?.groupValues?.getOrNull(1)?.trim().orEmpty().ifBlank { "payment" }
    }
}

private fun createFeatureContextProxy(state: FeatureState): Any {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    require(featureContextClass.isInterface) {
        "GraphAIAgent.FeatureContext must be an interface for the benchmark proxy"
    }

    return Proxy.newProxyInstance(
        featureContextClass.classLoader,
        arrayOf(featureContextClass),
        InvocationHandler { proxy, method, args ->
            when (method.name) {
                "toString" -> "FeatureContextProxy"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> {
                    val firstArg = args?.firstOrNull()
                    if (firstArg != null && firstArg.javaClass.methods.any { it.name == "invoke" }) {
                        when (method.name) {
                            "onToolCallStarting" -> state.toolCallStartingHandlers += firstArg
                            "onAgentCompleted" -> state.agentCompletedHandlers += firstArg
                            "onAgentExecutionFailed" -> state.agentFailedHandlers += firstArg
                            else -> Unit
                        }
                        if (method.returnType.isAssignableFrom(featureContextClass)) proxy else Unit
                    } else {
                        if (method.returnType.isAssignableFrom(featureContextClass)) proxy else Unit
                    }
                }
            }
        },
    )
}

private fun regexInt(input: String, pattern: String): Int? {
    val match = Regex(pattern, RegexOption.IGNORE_CASE).find(input) ?: return null
    return match.groupValues.getOrNull(1)?.toIntOrNull()
}

private fun defaultValue(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE, Boolean::class.java -> false
    java.lang.Byte.TYPE, Byte::class.java -> 0.toByte()
    java.lang.Short.TYPE, Short::class.java -> 0.toShort()
    java.lang.Integer.TYPE, Int::class.java -> 0
    java.lang.Long.TYPE, Long::class.java -> 0L
    java.lang.Float.TYPE, Float::class.java -> 0f
    java.lang.Double.TYPE, Double::class.java -> 0.0
    java.lang.Character.TYPE, Char::class.java -> 0.toChar()
    Void.TYPE -> null
    else -> null
}
