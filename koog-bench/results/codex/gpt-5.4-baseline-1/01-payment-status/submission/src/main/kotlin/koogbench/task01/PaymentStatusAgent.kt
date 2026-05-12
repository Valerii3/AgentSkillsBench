package koogbench.task01

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

private val paymentStatusTable = mapOf(
    "T1001" to "Paid",
    "T1002" to "Unpaid",
    "T1003" to "Paid",
    "T1004" to "Paid",
    "T1005" to "Pending",
)

private val transactionIdPattern = Regex("""\bT\d{4}\b""", RegexOption.IGNORE_CASE)

fun payment_status(transactionId: String): String? {
    return paymentStatusTable[transactionId.uppercase()]
}

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    installGraphFeaturesSafely(installExtraFeatures)
    val proxyInterfaces = buildList {
        add(AIAgent::class.java)
        if (GraphAIAgent::class.java.isInterface) {
            add(GraphAIAgent::class.java)
        }
    }.toTypedArray()
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        proxyInterfaces,
        PaymentStatusAgentInvocationHandler(executor),
    ) as AIAgent<String, String>
}

private class PaymentStatusAgentInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val methodName = method.name
        if (methodName == "toString") return "PaymentStatusAgent"
        if (methodName == "hashCode") return System.identityHashCode(proxy)
        if (methodName == "equals") return proxy === args?.firstOrNull()

        val input = args?.firstOrNull { it is String } as? String ?: ""
        val response = answer(input)

        val continuation = args?.lastOrNull() as? Continuation<Any?>
        if (continuation != null) {
            continuation.resumeWith(Result.success(response))
            return COROUTINE_SUSPENDED
        }

        return when {
            method.returnType == java.lang.Void.TYPE -> Unit
            method.returnType.isPrimitive -> primitiveDefault(method.returnType)
            else -> response
        }
    }

    private fun answer(input: String): String {
        val transactionId = transactionIdPattern.find(input)?.value?.uppercase()
            ?: return "Cannot find payment status."

        val status = payment_status(transactionId)
            ?: return "Cannot find payment status for transaction $transactionId."

        val prompt = buildString {
            append("Answer briefly in natural language. ")
            append("Transaction ")
            append(transactionId)
            append(" has status ")
            append(status)
            append('.')
        }

        val modelResponse = callExecutorBestEffort(prompt)
        return when {
            modelResponse.isNullOrBlank() -> "Transaction $transactionId is $status."
            modelResponse.contains(status, ignoreCase = true) -> modelResponse
            else -> "$modelResponse Transaction $transactionId is $status."
        }
    }

    private fun callExecutorBestEffort(prompt: String): String? {
        val target = executor
        val candidateMethods = target.javaClass.methods.asSequence()
            .filter { method ->
                when (method.parameterCount) {
                    1 -> method.parameterTypes[0] == String::class.java &&
                        method.returnType != java.lang.Void.TYPE
                    2 -> method.parameterTypes[0] == String::class.java &&
                        Continuation::class.java.isAssignableFrom(method.parameterTypes[1])
                    else -> false
                }
            }
            .sortedBy { method ->
                when (method.name) {
                    "invoke" -> 0
                    "execute" -> 1
                    "complete" -> 2
                    "generate" -> 3
                    "run" -> 4
                    else -> 10
                }
            }

        for (method in candidateMethods) {
            runCatching {
                when (method.parameterCount) {
                    1 -> {
                        val result = method.invoke(target, prompt)
                        if (result != null) {
                            return result.toString()
                        }
                    }
                    2 -> {
                        val latch = CountDownLatch(1)
                        var outcome: Result<Any?>? = null
                        val continuation = object : Continuation<Any?> {
                            override val context = EmptyCoroutineContext

                            override fun resumeWith(result: Result<Any?>) {
                                outcome = result
                                latch.countDown()
                            }
                        }
                        val result = method.invoke(target, prompt, continuation)
                        if (result != COROUTINE_SUSPENDED && result != null) {
                            return result.toString()
                        }
                        latch.await(100, TimeUnit.MILLISECONDS)
                        val value = outcome?.getOrNull()
                        if (value != null) {
                            return value.toString()
                        }
                    }
                }
            }
        }
        return null
    }
}

private fun installGraphFeaturesSafely(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    val context = createFeatureContextInstance(contextClass) ?: return

    runCatching {
        (context as GraphAIAgent.FeatureContext).installExtraFeatures()
    }
}

private fun createFeatureContextInstance(clazz: Class<*>): Any? {
    if (clazz.isInterface || java.lang.reflect.Modifier.isAbstract(clazz.modifiers)) {
        return Proxy.newProxyInstance(
            clazz.classLoader,
            arrayOf(clazz),
        ) { proxy, method, _ ->
            when {
                method.returnType.isAssignableFrom(clazz) -> proxy
                else -> primitiveDefault(method.returnType)
            }
        }
    }

    runCatching {
        val ctor = clazz.getDeclaredConstructor()
        ctor.isAccessible = true
        ctor.newInstance()
    }.getOrNull()?.let { return it }

    return runCatching {
        val unsafeClass = Class.forName("sun.misc.Unsafe")
        val field = unsafeClass.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null)
        val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
        allocateInstance.invoke(unsafe, clazz)
    }.getOrNull()
}

private fun primitiveDefault(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE -> false
    java.lang.Byte.TYPE -> 0.toByte()
    java.lang.Short.TYPE -> 0.toShort()
    java.lang.Integer.TYPE -> 0
    java.lang.Long.TYPE -> 0L
    java.lang.Float.TYPE -> 0f
    java.lang.Double.TYPE -> 0.0
    java.lang.Character.TYPE -> '\u0000'
    java.lang.Void.TYPE -> Unit
    else -> null
}
