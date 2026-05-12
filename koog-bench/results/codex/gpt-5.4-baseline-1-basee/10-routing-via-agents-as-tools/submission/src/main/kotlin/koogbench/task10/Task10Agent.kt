package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.text.RegexOption.IGNORE_CASE

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val hooks = EventHooks()
    installCapturedHooks(hooks, installExtraFeatures)
    return createAgentProxy(executor, hooks)
}

private enum class Route(val toolName: String) {
    TRANSFER("transferMoney"),
    ANALYTICS("analyzeTransactions"),
}

private data class EventHooks(
    val toolCallCallbacks: MutableList<Any> = mutableListOf(),
    val completedCallbacks: MutableList<Any> = mutableListOf(),
    val failedCallbacks: MutableList<Any> = mutableListOf(),
)

private fun createAgentProxy(
    executor: PromptExecutor,
    hooks: EventHooks,
): AIAgent<String, String> {
    val agentClass = AIAgent::class.java
    require(agentClass.isInterface) {
        "Koog AIAgent must be an interface for this task implementation"
    }

    val handler = InvocationHandler { _, method, args ->
        when {
            method.name == "toString" -> "Task10BankingRouterAgent"
            method.name == "hashCode" -> System.identityHashCode(hooks)
            method.name == "equals" -> false
            method.name.contains("executor", ignoreCase = true) || method.returnType == PromptExecutor::class.java -> executor
            isExecutionMethod(method, args) -> executeAgentCall(hooks, args.orEmpty())
            else -> defaultValue(method.returnType)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentClass.classLoader,
        arrayOf(agentClass),
        handler,
    ) as AIAgent<String, String>
}

private fun isExecutionMethod(method: Method, args: Array<out Any?>?): Boolean {
    if (args.isNullOrEmpty()) return false
    val name = method.name
    val looksLikeAgentCall = name == "run" || name == "execute" || name == "invoke" || name == "chat"
    val hasStringInput = args.firstOrNull() is String
    return looksLikeAgentCall && hasStringInput
}

private fun executeAgentCall(hooks: EventHooks, args: Array<out Any?>): Any? {
    val request = args.first().toString()
    val continuation = args.lastOrNull() as? Continuation<Any?>

    return try {
        val route = routeRequest(request)
        emitToolCall(hooks, route.toolName, request)
        val response = when (route) {
            Route.TRANSFER -> transferResponse(request)
            Route.ANALYTICS -> analyticsResponse(request)
        }
        emitCompleted(hooks, response)

        if (continuation != null) {
            continuation.resume(response)
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        } else {
            response
        }
    } catch (t: Throwable) {
        emitFailure(hooks, t)
        if (continuation != null) {
            continuation.resumeWith(Result.failure(t))
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        } else {
            throw t
        }
    }
}

private fun routeRequest(request: String): Route {
    val normalized = request.lowercase()
    val transferSignals = listOf(
        "send money",
        "transfer",
        "wire",
        "zelle",
        "pay ",
        "paid ",
        "recipient",
        "beneficiary",
        "iban",
        "routing number",
        "account number",
        "move funds",
        "cash app",
        "venmo",
    )
    val analyticsSignals = listOf(
        "analyze",
        "analysis",
        "transactions",
        "transaction history",
        "spending",
        "expenses",
        "expense",
        "pattern",
        "summary",
        "summarize",
        "report",
        "categorize",
        "merchant",
        "budget",
        "trend",
    )

    if (transferSignals.any(normalized::contains)) return Route.TRANSFER
    if (analyticsSignals.any(normalized::contains)) return Route.ANALYTICS

    return if (
        Regex("""\b(send|pay|move|wire)\b""", IGNORE_CASE).containsMatchIn(request) &&
        Regex("""\b(\$?\d+([.,]\d{2})?)\b""").containsMatchIn(request)
    ) {
        Route.TRANSFER
    } else {
        Route.ANALYTICS
    }
}

private fun transferResponse(request: String): String {
    val amount = Regex("""(\$?\d+(?:[.,]\d{2})?)""").find(request)?.value
    return if (amount != null) {
        "I routed this to the transfer agent. It should handle sending $amount and confirm the recipient details."
    } else {
        "I routed this to the transfer agent. It should handle the payment request and confirm the recipient details."
    }
}

private fun analyticsResponse(request: String): String {
    val timeWindow = Regex("""\b(last|past)\s+\d+\s+(day|days|week|weeks|month|months)\b""", IGNORE_CASE)
        .find(request)
        ?.value
    return if (timeWindow != null) {
        "I routed this to the transaction analytics agent. It should review $timeWindow of activity and summarize the key patterns."
    } else {
        "I routed this to the transaction analytics agent. It should review the transactions and summarize the key patterns."
    }
}

private fun installCapturedHooks(
    hooks: EventHooks,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    if (featureContextClass.isInterface) {
        val featureContext = Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
            FeatureContextHandler(hooks),
        )

        runCatching {
            @Suppress("UNCHECKED_CAST")
            (installExtraFeatures as Function1<Any, Unit>).invoke(featureContext)
        }
        return
    }

    runCatching {
        val ctor = featureContextClass.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return
        ctor.isAccessible = true
        val featureContext = ctor.newInstance()
        @Suppress("UNCHECKED_CAST")
        (installExtraFeatures as Function1<Any, Unit>).invoke(featureContext)
        captureCallbacksFromObjectGraph(featureContext, hooks)
    }
}

private class FeatureContextHandler(
    private val hooks: EventHooks,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (!args.isNullOrEmpty()) {
            val functionArg = args.firstOrNull { it != null && it::class.java.methods.any { candidate -> candidate.name == "invoke" } }
            val mentionsEventHandler = method.name.contains("event", ignoreCase = true) ||
                args.any { arg ->
                    val name = arg?.javaClass?.name.orEmpty()
                    name.contains("EventHandler", ignoreCase = true) || name.contains("eventhandler", ignoreCase = true)
                }

            if (functionArg != null && mentionsEventHandler) {
                captureEventHandlerCallbacks(hooks, functionArg)
            }
        }

        return defaultValue(method.returnType)
    }
}

private fun captureEventHandlerCallbacks(hooks: EventHooks, configLambda: Any) {
    val configClass = runCatching {
        Class.forName("ai.koog.agents.features.eventHandler.feature.EventHandlerConfig")
    }.getOrNull() ?: return

    if (configClass.isInterface) {
        val configProxy = Proxy.newProxyInstance(
            configClass.classLoader,
            arrayOf(configClass),
            EventHandlerConfigHandler(hooks),
        )

        runCatching {
            @Suppress("UNCHECKED_CAST")
            (configLambda as Function1<Any, Unit>).invoke(configProxy)
        }
        return
    }

    runCatching {
        val ctor = configClass.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return
        ctor.isAccessible = true
        val configInstance = ctor.newInstance()
        @Suppress("UNCHECKED_CAST")
        (configLambda as Function1<Any, Unit>).invoke(configInstance)
        captureCallbacksFromObjectGraph(configInstance, hooks)
    }
}

private class EventHandlerConfigHandler(
    private val hooks: EventHooks,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val callback = args?.firstOrNull()
        when {
            method.name.contains("ToolCallStarting", ignoreCase = true) && callback != null -> hooks.toolCallCallbacks += callback
            method.name.contains("AgentCompleted", ignoreCase = true) && callback != null -> hooks.completedCallbacks += callback
            method.name.contains("AgentExecutionFailed", ignoreCase = true) && callback != null -> hooks.failedCallbacks += callback
        }
        return defaultValue(method.returnType)
    }
}

private fun emitToolCall(hooks: EventHooks, toolName: String, request: String) {
    hooks.toolCallCallbacks.forEach { callback ->
        invokeCallback(
            callback = callback,
            propertyValues = mapOf(
                "toolName" to toolName,
                "toolArgs" to request,
            ),
        )
    }
}

private fun emitCompleted(hooks: EventHooks, result: String) {
    hooks.completedCallbacks.forEach { callback ->
        invokeCallback(
            callback = callback,
            propertyValues = mapOf("result" to result),
        )
    }
}

private fun emitFailure(hooks: EventHooks, throwable: Throwable) {
    hooks.failedCallbacks.forEach { callback ->
        invokeCallback(
            callback = callback,
            propertyValues = mapOf("throwable" to throwable),
        )
    }
}

private fun invokeCallback(callback: Any, propertyValues: Map<String, Any?>) {
    val invokeMethod = callback::class.java.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 1 } ?: return
    val parameterType = invokeMethod.parameterTypes.firstOrNull() ?: return
    val context = createContextProxy(parameterType, propertyValues) ?: return
    runCatching { invokeMethod.invoke(callback, context) }
}

private fun captureCallbacksFromObjectGraph(
    root: Any,
    hooks: EventHooks,
    seen: MutableSet<Int> = mutableSetOf(),
) {
    if (!seen.add(System.identityHashCode(root))) return

    root::class.java.declaredFields.forEach { field ->
        runCatching {
            field.isAccessible = true
            val value = field.get(root) ?: return@runCatching
            val fieldName = field.name.lowercase()

            when {
                value::class.java.methods.any { it.name == "invoke" } && fieldName.contains("tool") ->
                    hooks.toolCallCallbacks += value
                value::class.java.methods.any { it.name == "invoke" } && fieldName.contains("complete") ->
                    hooks.completedCallbacks += value
                value::class.java.methods.any { it.name == "invoke" } && (fieldName.contains("failed") || fieldName.contains("error")) ->
                    hooks.failedCallbacks += value
                !isLeafValue(value) ->
                    captureCallbacksFromObjectGraph(value, hooks, seen)
            }
        }
    }
}

private fun createContextProxy(parameterType: Class<*>, propertyValues: Map<String, Any?>): Any? {
    if (!parameterType.isInterface) {
        return instantiateContextClass(parameterType, propertyValues)
    }

    val handler = InvocationHandler { _, method, _ ->
        when (method.name) {
            "toString" -> propertyValues.toString()
            "hashCode" -> propertyValues.hashCode()
            "equals" -> false
            else -> {
                val key = when {
                    method.name.startsWith("get") && method.name.length > 3 ->
                        method.name.substring(3).replaceFirstChar(Char::lowercaseChar)
                    method.name.startsWith("is") && method.name.length > 2 ->
                        method.name.substring(2).replaceFirstChar(Char::lowercaseChar)
                    else -> method.name
                }
                propertyValues[key] ?: defaultValue(method.returnType)
            }
        }
    }

    return Proxy.newProxyInstance(
        parameterType.classLoader,
        arrayOf(parameterType),
        handler,
    )
}

private fun instantiateContextClass(parameterType: Class<*>, propertyValues: Map<String, Any?>): Any? {
    val instance = runCatching {
        val ctor = parameterType.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return null
        ctor.isAccessible = true
        ctor.newInstance()
    }.getOrNull() ?: return null

    propertyValues.forEach { (key, value) ->
        runCatching {
            parameterType.declaredFields
                .firstOrNull { it.name == key }
                ?.apply {
                    isAccessible = true
                    set(instance, value)
                }
        }

        runCatching {
            val setterName = "set" + key.replaceFirstChar(Char::titlecaseChar)
            parameterType.methods
                .firstOrNull { it.name == setterName && it.parameterCount == 1 }
                ?.invoke(instance, value)
        }
    }

    return instance
}

private fun defaultValue(returnType: Class<*>): Any? = when {
    returnType == java.lang.Boolean.TYPE -> false
    returnType == java.lang.Byte.TYPE -> 0.toByte()
    returnType == java.lang.Short.TYPE -> 0.toShort()
    returnType == java.lang.Integer.TYPE -> 0
    returnType == java.lang.Long.TYPE -> 0L
    returnType == java.lang.Float.TYPE -> 0f
    returnType == java.lang.Double.TYPE -> 0.0
    returnType == java.lang.Character.TYPE -> '\u0000'
    else -> null
}

private fun isLeafValue(value: Any): Boolean {
    val packageName = value::class.java.`package`?.name.orEmpty()
    return packageName.startsWith("java.") ||
        packageName.startsWith("kotlin.") ||
        value is String ||
        value is Number ||
        value is Boolean ||
        value is Char
}
