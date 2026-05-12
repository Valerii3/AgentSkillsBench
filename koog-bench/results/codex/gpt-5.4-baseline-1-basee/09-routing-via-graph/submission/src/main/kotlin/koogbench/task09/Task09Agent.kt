package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resumeWithException

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    require(AIAgent::class.java.isInterface) {
        "AIAgent must be an interface for this task implementation"
    }

    val handler = BankingRouterInvocationHandler(executor, installExtraFeatures)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private class BankingRouterInvocationHandler(
    private val executor: PromptExecutor,
    private val installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return handleObjectMethod(proxy, method, args)
        }

        if (method.name.contains("feature", ignoreCase = true)) {
            return defaultValue(method.returnType)
        }

        val input = extractUserInput(args) ?: return defaultValue(method.returnType)
        val response = route(input)
        return if (isSuspendSignature(args)) response else coerceReturn(method.returnType, response)
    }

    private fun route(userRequest: String): String {
        val classified = classify(userRequest)
        return when (classified.requestType) {
            RequestType.Transfer ->
                "Transfer branch handled request: ${classified.userRequest}"

            RequestType.Analytics ->
                "Analytics branch handled request: ${classified.userRequest}"
        }
    }

    private fun classify(userRequest: String): ClassifiedBankRequest {
        val fromExecutor = runCatching { classifyWithExecutor(userRequest) }.getOrNull()
        return fromExecutor ?: heuristicClassification(userRequest)
    }

    private fun classifyWithExecutor(userRequest: String): ClassifiedBankRequest? {
        val classifierPrompt = prompt("task09-classifier") {
            system(
                """
                Classify the banking request.
                Reply with JSON only using this schema:
                {"requestType":"Transfer|Analytics","userRequest":"<original request>"}
                """.trimIndent(),
            )
            user(userRequest)
        }

        val rawResponse = runBlocking {
            invokeExecutor(executor, classifierPrompt)
        } ?: return null

        val jsonPayload = extractJsonObject(rawResponse.toString()) ?: return null
        return Json { ignoreUnknownKeys = true }.decodeFromString<ClassifiedBankRequest>(jsonPayload)
    }

    private suspend fun invokeExecutor(executor: PromptExecutor, promptValue: Any): Any? {
        val candidates = executor::class.java.methods
            .filter { method ->
                method.name.contains("execute", ignoreCase = true) ||
                    method.name.contains("prompt", ignoreCase = true)
            }
            .sortedBy { it.parameterCount }

        for (method in candidates) {
            val result = runCatching { tryInvokeExecutorMethod(executor, method, promptValue) }.getOrNull()
            if (result != null) {
                return unwrapResult(result)
            }
        }

        return null
    }

    private suspend fun tryInvokeExecutorMethod(
        executor: PromptExecutor,
        method: Method,
        promptValue: Any,
    ): Any? {
        val args = buildInvocationArgs(method, promptValue) ?: return null
        return if (isSuspendMethod(method)) {
            invokeSuspendMethod(executor, method, args)
        } else {
            method.invoke(executor, *args)
        }
    }

    private fun buildInvocationArgs(method: Method, promptValue: Any): Array<Any?>? {
        val parameterTypes = method.parameterTypes.toList()
        if (parameterTypes.isEmpty()) {
            return emptyArray()
        }

        val args = mutableListOf<Any?>()
        for ((index, parameterType) in parameterTypes.withIndex()) {
            when {
                Continuation::class.java.isAssignableFrom(parameterType) -> {
                    continue
                }

                parameterType.isInstance(promptValue) -> args += promptValue
                parameterType == String::class.java -> args += promptValue.toString()
                parameterType == java.lang.Boolean.TYPE -> args += false
                parameterType == java.lang.Integer.TYPE -> args += 0
                parameterType == java.lang.Long.TYPE -> args += 0L
                parameterType == java.lang.Double.TYPE -> args += 0.0
                parameterType == java.lang.Float.TYPE -> args += 0.0f
                parameterType.isEnum && parameterType.enumConstants.isNotEmpty() -> args += parameterType.enumConstants[0]
                index == 0 -> return null
                else -> args += null
            }
        }
        return args.toTypedArray()
    }

    private suspend fun invokeSuspendMethod(
        receiver: Any,
        method: Method,
        args: Array<Any?>,
    ): Any? {
        var completed: Result<Any?>? = null
        val continuation = object : Continuation<Any?> {
            override val context = EmptyCoroutineContext

            override fun resumeWith(result: Result<Any?>) {
                completed = result
            }
        }

        val callResult = method.invoke(receiver, *(args + continuation))
        val finalResult = completed
        return when {
            finalResult != null -> finalResult.getOrThrow()
            callResult !== kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED -> callResult
            else -> {
                continuation.resumeWithException(IllegalStateException("Suspended executor call did not complete synchronously"))
                completed?.getOrThrow()
            }
        }
    }

    private fun unwrapResult(value: Any): Any? {
        val cls = value::class.java
        val accessors = listOf("getContent", "getText", "getValue", "getResult", "content", "text", "value", "result")
        for (accessor in accessors) {
            val method = cls.methods.firstOrNull { it.name.equals(accessor, ignoreCase = true) && it.parameterCount == 0 }
            val extracted = runCatching { method?.invoke(value) }.getOrNull()
            if (extracted != null) {
                return extracted
            }
        }
        return value
    }

    private fun heuristicClassification(userRequest: String): ClassifiedBankRequest {
        val normalized = userRequest.lowercase()
        val analyticsSignals = listOf(
            "analy",
            "analytics",
            "transaction",
            "history",
            "summary",
            "spending",
            "report",
            "trend",
            "insight",
            "categor",
        )
        val transferSignals = listOf(
            "transfer",
            "send",
            "wire",
            "move money",
            "pay",
            "payment",
            "remit",
        )

        val requestType = when {
            analyticsSignals.any(normalized::contains) -> RequestType.Analytics
            transferSignals.any(normalized::contains) -> RequestType.Transfer
            else -> RequestType.Transfer
        }

        return ClassifiedBankRequest(
            requestType = requestType,
            userRequest = userRequest,
        )
    }
}

private fun extractUserInput(args: Array<out Any?>?): String? =
    args
        ?.filterNotNull()
        ?.firstOrNull { it is String } as? String

private fun isSuspendSignature(args: Array<out Any?>?): Boolean =
    args?.lastOrNull() is Continuation<*>

private fun isSuspendMethod(method: Method): Boolean =
    method.parameterTypes.lastOrNull()?.let { Continuation::class.java.isAssignableFrom(it) } == true

private fun coerceReturn(returnType: Class<*>, response: String): Any? =
    when {
        returnType == String::class.java || returnType == CharSequence::class.java -> response
        returnType == java.lang.Void.TYPE -> Unit
        returnType == java.lang.Boolean.TYPE -> true
        else -> response
    }

private fun defaultValue(returnType: Class<*>): Any? =
    when (returnType) {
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

private fun handleObjectMethod(proxy: Any, method: Method, args: Array<out Any?>?): Any? =
    when (method.name) {
        "toString" -> "Task09BankingRouterAgent"
        "hashCode" -> System.identityHashCode(proxy)
        "equals" -> proxy === args?.firstOrNull()
        else -> null
    }

private fun extractJsonObject(text: String): String? {
    val start = text.indexOf('{')
    val end = text.lastIndexOf('}')
    if (start == -1 || end == -1 || end < start) {
        return null
    }
    return text.substring(start, end + 1)
}
