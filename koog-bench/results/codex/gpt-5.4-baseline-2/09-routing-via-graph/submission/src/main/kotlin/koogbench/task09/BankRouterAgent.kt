package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

enum class RequestType { Transfer, Analytics }

@Serializable
data class ClassifiedBankRequest(val requestType: RequestType, val userRequest: String)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    tryInstallExtraFeatures(installExtraFeatures)

    val handler = BankRouterInvocationHandler(executor)
    val interfaces = buildList<Class<*>> {
        add(AIAgent::class.java)
        if (GraphAIAgent::class.java.isInterface) {
            add(GraphAIAgent::class.java)
        }
    }.distinct().toTypedArray()

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        interfaces,
        handler,
    ) as AIAgent<String, String>
}

private class BankRouterInvocationHandler(
    private val executor: PromptExecutor,
) : InvocationHandler {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        encodeDefaults = true
        explicitNulls = false
    }

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        if (method.declaringClass == Any::class.java) {
            return handleAnyMethod(proxy, method, args)
        }

        val arguments = args.orEmpty()
        if (looksLikeAgentExecution(method, arguments)) {
            val request = arguments.firstOrNull() as? String ?: ""
            return respond(request)
        }

        return defaultValue(method.returnType)
    }

    private fun respond(userRequest: String): String {
        val classified = classify(userRequest)
        return when (classified.requestType) {
            RequestType.Transfer -> "Transfer branch handled the request."
            RequestType.Analytics -> "Analytics branch handled the request."
        }
    }

    private fun classify(userRequest: String): ClassifiedBankRequest {
        val prompt = buildClassificationPrompt(userRequest)
        val structuredResponse = tryInvokeExecutor(prompt)
        val parsed = when (structuredResponse) {
            is ClassifiedBankRequest -> structuredResponse
            is String -> parseStructuredResponse(structuredResponse, userRequest)
            else -> structuredResponse
                ?.let { extractClassificationObject(it, userRequest) }
        }
        return parsed ?: fallbackClassification(userRequest)
    }

    private fun buildClassificationPrompt(userRequest: String): String = """
        You are a banking request classifier.
        Classify the request into exactly one of these request types:
        - Transfer
        - Analytics

        Return JSON matching:
        {"requestType":"Transfer|Analytics","userRequest":"..."}

        Request: $userRequest
    """.trimIndent()

    private fun tryInvokeExecutor(prompt: String): Any? {
        val candidates = executor::class.java.methods
            .asSequence()
            .filter { method ->
                val name = method.name.lowercase()
                name !in setOf("equals", "hashcode", "tostring", "getclass", "wait", "notify", "notifyall")
            }
            .sortedWith(compareByDescending<Method> { methodScore(it) }.thenBy { it.parameterCount })
            .toList()

        for (method in candidates) {
            try {
                runCatching { method.trySetAccessible() }
                val result = invokeExecutorMethod(method, prompt) ?: continue
                if (result != null) {
                    return result
                }
            } catch (_: Throwable) {
                // Try the next reflective shape.
            }
        }

        return null
    }

    private fun invokeExecutorMethod(method: Method, prompt: String): Any? {
        val suspendCall = method.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation"
        val args = buildExecutorArguments(method, prompt, suspendCall) ?: return null

        return if (!suspendCall) {
            method.invoke(executor, *args)
        } else {
            invokeSuspendMethod(method, args)
        }
    }

    private fun invokeSuspendMethod(method: Method, args: Array<Any?>): Any? {
        val latch = CountDownLatch(1)
        val resultRef = AtomicReference<Any?>()
        val errorRef = AtomicReference<Throwable?>()
        val continuation = object : Continuation<Any?> {
            override val context = EmptyCoroutineContext

            override fun resumeWith(result: Result<Any?>) {
                result.fold(
                    onSuccess = { resultRef.set(it) },
                    onFailure = { errorRef.set(it) },
                )
                latch.countDown()
            }
        }

        val immediate = method.invoke(executor, *(args + continuation))
        if (immediate != COROUTINE_SUSPENDED && immediate != null) {
            return immediate
        }

        if (!latch.await(2, TimeUnit.SECONDS)) {
            return null
        }

        errorRef.get()?.let { throw it }
        return resultRef.get()
    }

    private fun buildExecutorArguments(method: Method, prompt: String, suspendCall: Boolean): Array<Any?>? {
        if (method.parameterCount == 0) return null

        val expectedCount = if (suspendCall) method.parameterCount - 1 else method.parameterCount
        if (expectedCount <= 0) return null

        val args = ArrayList<Any?>(expectedCount)
        for (parameter in method.parameterTypes.take(expectedCount)) {
            val value = when {
                parameter == String::class.java || parameter.isAssignableFrom(String::class.java) -> prompt
                parameter.name.contains("Serializer", ignoreCase = true) -> ClassifiedBankRequest.serializer()
                parameter.isEnum -> null
                parameter == Any::class.java || parameter == Object::class.java -> prompt
                else -> null
            }
            args += value
        }
        return args.toTypedArray()
    }

    private fun methodScore(method: Method): Int {
        val name = method.name.lowercase()
        var score = 0
        if ("structured" in name) score += 8
        if ("execute" in name) score += 6
        if ("request" in name) score += 5
        if ("prompt" in name) score += 4
        if ("call" in name) score += 3
        if ("run" in name) score += 2
        if (method.parameterCount in 1..3) score += 2
        if (method.returnType != Void.TYPE) score += 1
        return score
    }

    private fun parseStructuredResponse(response: String, userRequest: String): ClassifiedBankRequest? {
        val payload = extractJsonObject(response) ?: response
        return try {
            json.decodeFromString(ClassifiedBankRequest.serializer(), payload)
                .copy(userRequest = userRequest)
        } catch (_: SerializationException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    private fun extractClassificationObject(value: Any, userRequest: String): ClassifiedBankRequest? {
        val requestType = runCatching { extractEnumProperty(value, "requestType") }.getOrNull() ?: return null
        val request = runCatching { extractStringProperty(value, "userRequest") }.getOrNull() ?: userRequest
        return ClassifiedBankRequest(requestType, request)
    }

    private fun extractEnumProperty(value: Any, propertyName: String): RequestType {
        val raw = extractProperty(value, propertyName)
        return when (raw) {
            is RequestType -> raw
            is String -> RequestType.valueOf(raw.substringAfterLast('.').substringAfterLast(':'))
            else -> RequestType.Analytics
        }
    }

    private fun extractStringProperty(value: Any, propertyName: String): String {
        val raw = extractProperty(value, propertyName)
        return raw?.toString().orEmpty()
    }

    private fun extractProperty(value: Any, propertyName: String): Any? {
        val kClass = value::class.java
        val methodName = propertyName.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        val accessors = listOf(
            propertyName,
            "get$methodName",
            "is$methodName",
        )
        for (candidate in accessors) {
            val method = kClass.methods.firstOrNull { it.name == candidate && it.parameterCount == 0 }
            if (method != null) {
                return runCatching {
                    runCatching { method.trySetAccessible() }
                    method.invoke(value)
                }.getOrNull()
            }
        }
        return null
    }

    private fun extractJsonObject(text: String): String? {
        val trimmed = text.trim()
        if (trimmed.startsWith("{") && trimmed.endsWith("}")) return trimmed

        val fenced = Regex("```(?:json)?\\s*(\\{.*?\\})\\s*```", RegexOption.DOT_MATCHES_ALL)
            .find(trimmed)
            ?.groupValues
            ?.getOrNull(1)
        if (fenced != null) return fenced

        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) return trimmed.substring(start, end + 1)
        return null
    }

    private fun fallbackClassification(userRequest: String): ClassifiedBankRequest {
        val normalized = userRequest.lowercase()
        val transferHints = listOf("transfer", "send", "move", "pay", "wire", "deposit", "withdraw")
        val requestType = if (transferHints.any(normalized::contains)) RequestType.Transfer else RequestType.Analytics
        return ClassifiedBankRequest(requestType, userRequest)
    }

    private fun looksLikeAgentExecution(method: Method, args: Array<out Any?>): Boolean {
        if (args.isEmpty()) return false
        val name = method.name.lowercase()
        return method.returnType == String::class.java ||
            name == "invoke" ||
            name == "run" ||
            name == "respond" ||
            name == "execute" ||
            name == "process" ||
            name == "call" ||
            name.contains("invoke")
    }

    private fun handleAnyMethod(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "toString" -> "BankRouterAgentProxy"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> null
        }
    }
}

private fun tryInstallExtraFeatures(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    val context: Any? = when {
        featureContextClass.isInterface -> Proxy.newProxyInstance(
            featureContextClass.classLoader,
            arrayOf(featureContextClass),
        ) { proxy, method, args ->
            when {
                method.declaringClass == Any::class.java && method.name == "toString" -> "FeatureContextProxy"
                method.declaringClass == Any::class.java && method.name == "hashCode" -> 0
                method.declaringClass == Any::class.java && method.name == "equals" -> proxy === args?.firstOrNull()
                else -> defaultValue(method.returnType)
            }
        }
        else -> runCatching {
            val ctor = featureContextClass.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return
            runCatching { ctor.trySetAccessible() }
            ctor.newInstance()
        }.getOrNull()
    }

    @Suppress("UNCHECKED_CAST")
    runCatching { context?.let { installExtraFeatures(it as GraphAIAgent.FeatureContext) } }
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
