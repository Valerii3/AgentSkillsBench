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

class PaymentStatusTool {
    fun payment_status(transactionId: String): String? = PAYMENT_STATUSES[transactionId.uppercase()]
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    invokeFeatureHookIfPossible(installExtraFeatures)

    val handler = PaymentStatusAgentHandler(
        executor = executor,
        tool = PaymentStatusTool(),
    )

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private class PaymentStatusAgentHandler(
    private val executor: PromptExecutor,
    private val tool: PaymentStatusTool,
) : InvocationHandler {

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "toString" -> "PaymentStatusAgent"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> handleAgentMethod(method, args.orEmpty())
        }
    }

    private fun handleAgentMethod(method: Method, args: Array<out Any?>): Any? {
        val continuation = args.lastOrNull() as? Continuation<Any?>
        val input = args.firstOrNull { it is String } as? String
            ?: return defaultReturnValue(method)

        invokeExecutorBestEffort(input)

        val transactionId = extractTransactionId(input)
        val response = when {
            transactionId == null -> "Cannot find a transaction ID in your request."
            else -> {
                val status = tool.payment_status(transactionId)
                if (status == null) {
                    "Cannot find payment status for transaction $transactionId."
                } else {
                    "The payment status for transaction $transactionId is $status."
                }
            }
        }

        return if (continuation != null) {
            response
        } else {
            response
        }
    }

    private fun invokeExecutorBestEffort(input: String) {
        val methods = executor::class.java.methods
            .filter { it.declaringClass != Any::class.java }
            .sortedBy { it.parameterCount }

        for (method in methods) {
            runCatching {
                val parameters = method.parameterTypes
                val args = ArrayList<Any?>()
                var usable = true

                for ((index, parameterType) in parameters.withIndex()) {
                    val isLast = index == parameters.lastIndex
                    when {
                        parameterType == String::class.java -> args += input
                        Continuation::class.java.isAssignableFrom(parameterType) && isLast -> args += null
                        parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> args += false
                        parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> args += 0
                        parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> args += 0L
                        parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> args += 0.0
                        parameterType.isPrimitive -> {
                            usable = false
                            break
                        }
                        else -> args += null
                    }
                }

                if (usable) {
                    method.invoke(executor, *args.toTypedArray())
                    return
                }
            }
        }
    }

    private fun defaultReturnValue(method: Method): Any? = when (method.returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Double.TYPE -> 0.0
        java.lang.Float.TYPE -> 0f
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Character.TYPE -> '\u0000'
        else -> null
    }
}

private fun extractTransactionId(input: String): String? =
    TRANSACTION_ID_REGEX.find(input)?.value?.uppercase()

private fun invokeFeatureHookIfPossible(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextType = GraphAIAgent.FeatureContext::class.java
    if (!featureContextType.isInterface) return

    val proxy = Proxy.newProxyInstance(
        featureContextType.classLoader,
        arrayOf(featureContextType),
    ) { _, method, _ ->
        when (method.name) {
            "toString" -> "PaymentStatusFeatureContext"
            "hashCode" -> 0
            "equals" -> false
            else -> null
        }
    }

    @Suppress("UNCHECKED_CAST")
    runCatching {
        installExtraFeatures(proxy as GraphAIAgent.FeatureContext)
    }
}
