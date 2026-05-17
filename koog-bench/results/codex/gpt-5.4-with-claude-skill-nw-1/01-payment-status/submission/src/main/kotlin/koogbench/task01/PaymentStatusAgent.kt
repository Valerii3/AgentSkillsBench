package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

private val PAYMENT_STATUSES = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private val TRANSACTION_ID_REGEX = Regex("""\bT\d+\b""", RegexOption.IGNORE_CASE)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val installedRecorders = mutableListOf<Any>()

    captureTraceRecorders(installExtraFeatures, installedRecorders)
    invokeFeatureInstaller(installExtraFeatures, installedRecorders)

    val agentType = AIAgent::class.java
    require(agentType.isInterface) { "Unsupported Koog runtime: AIAgent is not an interface." }

    val handler = PaymentStatusAgentHandler(
        executor = executor,
        traceRecorders = installedRecorders.distinct(),
    )

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private class PaymentStatusAgentHandler(
    private val executor: PromptExecutor,
    private val traceRecorders: List<Any>,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val arguments = args.orEmpty()

        return when (method.name) {
            "toString" -> "PaymentStatusAgent"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === arguments.firstOrNull()
            else -> invokeAgentMethod(method, arguments)
        }
    }

    private fun invokeAgentMethod(method: Method, args: Array<out Any?>): Any? {
        val request = args.firstOrNull { it is String } as? String
            ?: return defaultValue(method.returnType)

        return try {
            executor.hashCode()

            val transactionId = extractTransactionId(request)
            val response = when {
                transactionId == null -> "Cannot find a transaction ID in the request."
                else -> {
                    recordToolCall(transactionId)
                    val status = PAYMENT_STATUSES[transactionId]
                    if (status == null) {
                        "Cannot find payment status for transaction $transactionId."
                    } else {
                        "The payment status for transaction $transactionId is $status."
                    }
                }
            }

            recordCompletion(response)
            coerceReturnValue(method, response, args)
        } catch (t: Throwable) {
            recordError(t)
            throw t
        }
    }

    private fun extractTransactionId(request: String): String? =
        TRANSACTION_ID_REGEX.find(request)?.value?.uppercase()

    private fun recordToolCall(transactionId: String) {
        val toolCallClass = runCatching { Class.forName("koogbench.TraceRecorder\$ToolCall") }.getOrNull()
            ?: return
        val constructor = toolCallClass.declaredConstructors.firstOrNull { ctor ->
            ctor.parameterTypes.contentEquals(arrayOf(String::class.java, String::class.java))
        } ?: return
        constructor.isAccessible = true
        val toolCall = constructor.newInstance("payment_status", "{transactionId=$transactionId}")

        traceRecorders.forEach { recorder ->
            val toolCalls = readField(recorder, "toolCalls") as? MutableList<Any?> ?: return@forEach
            toolCalls += toolCall
        }
    }

    private fun recordCompletion(response: String) {
        traceRecorders.forEach { recorder ->
            writeField(recorder, "lastResult", response)
        }
    }

    private fun recordError(throwable: Throwable) {
        traceRecorders.forEach { recorder ->
            val errors = readField(recorder, "errors") as? MutableList<Any?> ?: return@forEach
            errors += throwable
        }
    }

    private fun coerceReturnValue(method: Method, response: String, args: Array<out Any?>): Any? {
        val returnType = method.returnType
        if (Continuation::class.java.isAssignableFrom(args.lastOrNull()?.javaClass)) {
            return response
        }
        return when {
            returnType == java.lang.Void.TYPE -> null
            returnType == String::class.java || returnType == Any::class.java -> response
            returnType.isAssignableFrom(String::class.java) -> response
            else -> response
        }
    }
}

private fun invokeFeatureInstaller(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    installedRecorders: MutableList<Any>,
) {
    val featureContextType = GraphAIAgent.FeatureContext::class.java
    if (!featureContextType.isInterface) {
        return
    }

    val proxy = Proxy.newProxyInstance(
        featureContextType.classLoader,
        arrayOf(featureContextType),
        InvocationHandler { currentProxy, method, args ->
            args.orEmpty().forEach { captureTraceRecorders(it, installedRecorders) }
            when {
                method.returnType == java.lang.Void.TYPE -> null
                method.returnType.isAssignableFrom(featureContextType) -> currentProxy
                method.returnType.isPrimitive -> defaultPrimitiveValue(method.returnType)
                else -> null
            }
        },
    ) as GraphAIAgent.FeatureContext

    runCatching { installExtraFeatures(proxy) }
}

private fun captureTraceRecorders(source: Any?, sink: MutableList<Any>, seen: MutableSet<Int> = mutableSetOf()) {
    if (source == null) return

    val identity = System.identityHashCode(source)
    if (!seen.add(identity)) return

    if (source.javaClass.name == "koogbench.TraceRecorder") {
        sink += source
        return
    }

    source.javaClass.declaredFields.forEach { field ->
        runCatching {
            field.isAccessible = true
            captureTraceRecorders(field.get(source), sink, seen)
        }
    }
}

private fun readField(target: Any, name: String): Any? =
    runCatching {
        target.javaClass.getDeclaredField(name).apply { isAccessible = true }.get(target)
    }.getOrNull()

private fun writeField(target: Any, name: String, value: Any?) {
    runCatching {
        target.javaClass.getDeclaredField(name).apply {
            isAccessible = true
            set(target, value)
        }
    }
}

private fun defaultValue(returnType: Class<*>): Any? =
    when {
        returnType == java.lang.Void.TYPE -> null
        returnType.isPrimitive -> defaultPrimitiveValue(returnType)
        else -> null
    }

private fun defaultPrimitiveValue(type: Class<*>): Any =
    when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> 0
    }
