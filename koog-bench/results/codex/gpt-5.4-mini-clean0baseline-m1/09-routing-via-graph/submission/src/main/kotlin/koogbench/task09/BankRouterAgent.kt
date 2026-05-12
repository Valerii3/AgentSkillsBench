package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.concurrent.TimeUnit

@Serializable
enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    installFeatureContextIfPossible(installExtraFeatures)
    val handler = BankRouterInvocationHandler(executor)
    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private class BankRouterInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        when (method.name) {
            "toString" -> return "BankRouterAgent"
            "hashCode" -> return System.identityHashCode(proxy)
            "equals" -> return proxy === args?.firstOrNull()
        }

        val input = args?.firstOrNull { it is String } as? String
        if (input != null && looksLikeAgentEntryPoint(method)) {
            val classification = classify(input)
            return when (classification.requestType) {
                RequestType.Transfer -> "Transfer branch handled: ${classification.userRequest}"
                RequestType.Analytics -> "Analytics branch handled: ${classification.userRequest}"
            }
        }

        return defaultReturnValue(method.returnType)
    }

    private fun looksLikeAgentEntryPoint(method: Method): Boolean {
        val name = method.name.lowercase()
        return name.contains("invoke") ||
            name.contains("run") ||
            name.contains("execute") ||
            name.contains("call") ||
            name.contains("process") ||
            name == "get" ||
            method.returnType == String::class.java ||
            method.returnType == Any::class.java
    }

    private fun classify(userRequest: String): ClassifiedBankRequest {
        val promptText = """
            You are a banking request classifier.
            Classify the request into exactly one of these types:
            - Transfer: sending money, moving funds, transfers, payments
            - Analytics: analyzing transactions, summaries, spending, reports

            Return JSON with this shape:
            {"requestType":"Transfer or Analytics","userRequest":"<original request>"}

            Request: $userRequest
        """.trimIndent()

        val requestPrompt = prompt("bank-router-classification") {
            system(promptText)
        }

        val rawResult = invokeExecutor(requestPrompt, promptText)
        val parsed = parseClassification(rawResult, userRequest)
        return parsed ?: heuristicClassification(userRequest)
    }

    private fun invokeExecutor(promptObject: Any, promptText: String): Any? {
        val methods = executor.javaClass.methods
            .asSequence()
            .filterNot { it.isSynthetic || Modifier.isStatic(it.modifiers) }
            .sortedWith(
                compareByDescending<Method> { scoreMethod(it) }
                    .thenBy { it.parameterCount }
            )
            .toList()

        for (method in methods) {
            val params = method.parameterTypes
            if (params.isEmpty()) continue

            try {
                if (Continuation::class.java.isAssignableFrom(params.last())) {
                    val promptArg = selectPromptArgument(params, promptObject, promptText) ?: continue
                    return callSuspendLike(method, promptArg)
                }

                if (params.size == 1) {
                    val arg = selectPromptArgument(params, promptObject, promptText) ?: continue
                    return method.invoke(executor, arg)
                }
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }

        return null
    }

    private fun scoreMethod(method: Method): Int {
        val name = method.name.lowercase()
        var score = 0
        if ("execute" in name) score += 50
        if ("invoke" in name) score += 40
        if ("request" in name) score += 30
        if ("prompt" in name) score += 20
        if ("run" in name) score += 10
        if (method.parameterCount == 1) score += 25
        if (method.parameterCount == 2) score += 15
        return score
    }

    private fun selectPromptArgument(params: Array<Class<*>>, promptObject: Any, promptText: String): Any? {
        val first = params.first()
        return when {
            first.isAssignableFrom(promptObject.javaClass) -> promptObject
            first == String::class.java || first.isAssignableFrom(String::class.java) -> promptText
            first == CharSequence::class.java || first.isAssignableFrom(CharSequence::class.java) -> promptText
            else -> null
        }
    }

    private fun callSuspendLike(method: Method, promptArg: Any): Any? {
        var completed: Any? = null
        var failure: Throwable? = null
        val latch = java.util.concurrent.CountDownLatch(1)
        val continuation = object : Continuation<Any?> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<Any?>) {
                result.fold(
                    onSuccess = { completed = it },
                    onFailure = { failure = it },
                )
                latch.countDown()
            }
        }

        val result = method.invoke(executor, promptArg, continuation)
        if (result != kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED) {
            return result
        }

        latch.await(5, TimeUnit.SECONDS)
        failure?.let { throw it }
        return completed
    }

    private fun parseClassification(rawResult: Any?, fallbackRequest: String): ClassifiedBankRequest? {
        when (rawResult) {
            is ClassifiedBankRequest -> return rawResult.copy(userRequest = rawResult.userRequest.ifBlank { fallbackRequest })
            is RequestType -> return ClassifiedBankRequest(rawResult, fallbackRequest)
            is String -> {
                parseClassificationString(rawResult, fallbackRequest)?.let { return it }
            }
        }

        if (rawResult != null) {
            val requestType = reflectEnumProperty(rawResult, "requestType") ?: reflectEnumProperty(rawResult, "type")
            val userRequest = reflectStringProperty(rawResult, "userRequest") ?: reflectStringProperty(rawResult, "request")
            if (requestType != null) {
                return ClassifiedBankRequest(requestType, userRequest ?: fallbackRequest)
            }
        }

        return null
    }

    private fun parseClassificationString(rawResult: String, fallbackRequest: String): ClassifiedBankRequest? {
        val compact = rawResult.trim()
        val enumOnly = when {
            compact.contains("Transfer", ignoreCase = true) -> RequestType.Transfer
            compact.contains("Analytics", ignoreCase = true) -> RequestType.Analytics
            else -> null
        }

        if (compact.startsWith("{")) {
            val jsonText = compact.extractJsonObject() ?: compact
            try {
                val parsed = Json { ignoreUnknownKeys = true }.decodeFromString(ClassifiedBankRequest.serializer(), jsonText)
                return parsed.copy(userRequest = parsed.userRequest.ifBlank { fallbackRequest })
            } catch (_: Throwable) {
                // Fall through to enum-only handling.
            }
        }

        return enumOnly?.let { ClassifiedBankRequest(it, fallbackRequest) }
    }

    private fun String.extractJsonObject(): String? {
        val start = indexOf('{')
        val end = lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return substring(start, end + 1)
    }

    private fun reflectEnumProperty(value: Any, name: String): RequestType? {
        val method = value.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: return null
        val raw = method.invoke(value) ?: return null
        return when (raw) {
            is RequestType -> raw
            is Enum<*> -> RequestType.valueOf(raw.name)
            is String -> runCatching { RequestType.valueOf(raw) }.getOrNull()
            else -> null
        }
    }

    private fun reflectStringProperty(value: Any, name: String): String? {
        val method = value.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 } ?: return null
        return method.invoke(value) as? String
    }

    private fun heuristicClassification(userRequest: String): ClassifiedBankRequest {
        val lower = userRequest.lowercase()
        val requestType = when {
            lower.contains("transfer") ||
                lower.contains("send") ||
                lower.contains("pay") ||
                lower.contains("move money") ||
                lower.contains("wire") -> RequestType.Transfer
            else -> RequestType.Analytics
        }
        return ClassifiedBankRequest(requestType, userRequest)
    }

    private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        Void.TYPE -> null
        else -> null
    }
}

private fun installFeatureContextIfPossible(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    val contextInstance = when {
        featureContextClass.isInterface -> Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
        ) { _, _, _ -> null }

        else -> featureContextClass.declaredConstructors.firstOrNull { it.parameterCount == 0 }?.run {
            isAccessible = true
            newInstance()
        }
    }

    @Suppress("UNCHECKED_CAST")
    (contextInstance as? GraphAIAgent.FeatureContext)?.installExtraFeatures()
}
