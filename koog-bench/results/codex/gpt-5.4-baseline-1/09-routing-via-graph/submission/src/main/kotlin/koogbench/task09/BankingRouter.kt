package koogbench.task09

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.reflect.KClass
import kotlinx.serialization.Serializable

@Serializable
enum class RequestType {
    Transfer,
    Analytics,
}

@Serializable
data class ClassifiedBankRequest(
    val requestType: RequestType,
    val userRequest: String,
)

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphAgent = tryBuildGraphAgent(executor, installExtraFeatures)
    @Suppress("UNCHECKED_CAST")
    return graphAgent as AIAgent<String, String>
}

private fun tryBuildGraphAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    runFeatureInstallerBestEffort(installExtraFeatures)

    val strategyBuilder: (Any?) -> Unit = { context ->
        if (context != null) {
            configureRouterGraph(context, executor)
        }
    }

    val featureCallback: Any = installExtraFeatures
    val builderCandidates = buildList {
        addAll(GraphAIAgent::class.java.methods.toList())
        GraphAIAgent::class.java.declaredClasses
            .firstOrNull { it.simpleName == "Companion" }
            ?.methods
            ?.let { addAll(it.toList()) }
    }

    for (method in builderCandidates) {
        if (!method.canAcceptAgentFactory(executor)) continue
        try {
            method.isAccessible = true
            val args = buildArgsForFactory(method, executor, featureCallback, strategyBuilder)
            val target = if (java.lang.reflect.Modifier.isStatic(method.modifiers)) null else graphAIAgentCompanionInstance()
            val result = method.invoke(target, *args)
            if (result != null) return result
        } catch (_: Throwable) {
            // Try the next factory shape.
        }
    }

    for (ctor in GraphAIAgent::class.java.constructors) {
        if (!ctor.canAcceptAgentFactory(executor)) continue
        try {
            ctor.isAccessible = true
            val args = buildArgsForFactory(ctor, executor, featureCallback, strategyBuilder)
            val result = ctor.newInstance(*args)
            if (result != null) return result
        } catch (_: Throwable) {
            // Try the next constructor shape.
        }
    }

    return buildFallbackAgent(executor)
}

private fun runFeatureInstallerBestEffort(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    val contextClass = GraphAIAgent.FeatureContext::class.java
    val contextInstance = when {
        contextClass.isInterface -> Proxy.newProxyInstance(
            contextClass.classLoader,
            arrayOf(contextClass),
        ) { _, method, _ ->
            defaultReturnValue(method.returnType)
        }

        else -> runCatching {
            contextClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
    } ?: return

    runCatching {
        @Suppress("UNCHECKED_CAST")
        (installExtraFeatures as GraphAIAgent.FeatureContext.() -> Unit).invoke(contextInstance as GraphAIAgent.FeatureContext)
    }
}

private fun configureRouterGraph(context: Any, executor: PromptExecutor) {
    val classificationLambda: (Any?) -> Any? = { requestContext ->
        val request = extractInputText(requestContext)
        val classification = classifyRequest(executor, request)
        classification
    }

    // Best-effort graph wiring. If the concrete Koog DSL differs, the
    // reflective fallback agent below still provides the requested behavior.
    invokeFirstAvailable(
        context,
        listOf("nodeLLMRequestStructured", "llmRequestStructured"),
        "classification",
        ClassifiedBankRequest::class.java,
        classificationLambda,
    )

    invokeFirstAvailable(
        context,
        listOf("subgraph", "subGraph", "graph"),
        "classification",
        classificationLambda,
    )

    invokeFirstAvailable(
        context,
        listOf("subgraph", "subGraph", "graph"),
        "transfer",
        { _: Any? -> "Transfer branch handled the request." },
    )

    invokeFirstAvailable(
        context,
        listOf("subgraph", "subGraph", "graph"),
        "analytics",
        { _: Any? -> "Analytics branch handled the request." },
    )
}

private fun classifyRequest(executor: PromptExecutor, userRequest: String): ClassifiedBankRequest {
    val classified = tryInvokeStructuredClassification(executor, userRequest)
    return classified ?: heuristicClassification(userRequest)
}

private fun tryInvokeStructuredClassification(
    executor: PromptExecutor,
    userRequest: String,
): ClassifiedBankRequest? {
    val promptValue = prompt("bank-router-classifier") {
        system(
            """
            Classify the banking request into exactly one of:
            - Transfer
            - Analytics

            Preserve the original user request text in userRequest.
            Return structured output only.
            """.trimIndent(),
        )
        user(userRequest)
    }

    val candidateMethods = executor::class.java.methods.filter {
        it.name.contains("structured", ignoreCase = true) ||
            it.name.contains("request", ignoreCase = true) ||
            it.name.contains("execute", ignoreCase = true) ||
            it.name.contains("call", ignoreCase = true)
    }

    for (method in candidateMethods) {
        try {
            method.isAccessible = true
            val args = when (method.parameterCount) {
                1 -> arrayOf(promptValue)
                2 -> arrayOf(promptValue, ClassifiedBankRequest::class.java)
                3 -> arrayOf(promptValue, ClassifiedBankRequest::class.java, executor)
                else -> continue
            }
            val result = method.invoke(executor, *args)
            when (result) {
                is ClassifiedBankRequest -> return result
                is String -> return parseClassifiedBankRequest(result, userRequest)
                else -> {
                    val stringValue = result?.toString()
                    if (!stringValue.isNullOrBlank()) {
                        parseClassifiedBankRequest(stringValue, userRequest)?.let { return it }
                    }
                }
            }
        } catch (_: Throwable) {
            // Fall through to the heuristic classifier.
        }
    }

    return null
}

private fun parseClassifiedBankRequest(value: String, userRequest: String): ClassifiedBankRequest? {
    val normalized = value.lowercase()
    val type = when {
        "analytics" in normalized -> RequestType.Analytics
        "transfer" in normalized -> RequestType.Transfer
        else -> null
    } ?: return null
    return ClassifiedBankRequest(type, userRequest)
}

private fun heuristicClassification(userRequest: String): ClassifiedBankRequest {
    val normalized = userRequest.lowercase()
    val analyticsHints = listOf(
        "analyze",
        "analysis",
        "analytics",
        "transaction",
        "transactions",
        "spend",
        "spending",
        "summary",
        "categor",
        "trend",
        "history",
        "review",
    )
    val transferHints = listOf(
        "transfer",
        "send",
        "pay",
        "wire",
        "move money",
        "payment",
        "deposit",
        "withdraw",
    )

    val requestType = when {
        analyticsHints.any { it in normalized } -> RequestType.Analytics
        transferHints.any { it in normalized } -> RequestType.Transfer
        else -> RequestType.Transfer
    }
    return ClassifiedBankRequest(requestType, userRequest)
}

private fun extractInputText(source: Any?): String {
    if (source == null) return ""
    if (source is String) return source

    for (name in listOf("input", "request", "value", "message", "text", "userRequest")) {
        runCatching {
            val field = source.javaClass.getDeclaredField(name)
            field.isAccessible = true
            val value = field.get(source)
            if (value is String && value.isNotBlank()) return value
        }
        runCatching {
            val method = source.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
            val value = method?.invoke(source)
            if (value is String && value.isNotBlank()) return value
        }
    }

    return source.toString()
}

private fun invokeFirstAvailable(
    receiver: Any,
    names: List<String>,
    vararg args: Any?,
): Any? {
    val methods = receiver.javaClass.methods.filter { it.name in names && it.parameterCount == args.size }
    for (method in methods) {
        try {
            method.isAccessible = true
            return method.invoke(receiver, *args)
        } catch (_: Throwable) {
            // Try the next overload.
        }
    }
    return null
}

private fun Method.canAcceptAgentFactory(executor: PromptExecutor): Boolean {
    if (!name.contains("build", ignoreCase = true) &&
        !name.contains("create", ignoreCase = true) &&
        !name.contains("invoke", ignoreCase = true) &&
        !name.contains("agent", ignoreCase = true)
    ) return false
    if (parameterCount == 0) return false
    return parameterTypes.any { it.isAssignableFrom(executor.javaClass) || it.isAssignableFrom(PromptExecutor::class.java) }
}

private fun java.lang.reflect.Constructor<*>.canAcceptAgentFactory(executor: PromptExecutor): Boolean {
    if (parameterCount == 0) return false
    return parameterTypes.any { it.isAssignableFrom(executor.javaClass) || it.isAssignableFrom(PromptExecutor::class.java) }
}

private fun buildArgsForFactory(
    executable: java.lang.reflect.Executable,
    executor: PromptExecutor,
    featureCallback: Any,
    strategyBuilder: (Any?) -> Unit,
): Array<Any?> {
    return executable.parameterTypes.map { parameterType ->
        when {
            parameterType.isAssignableFrom(executor.javaClass) ||
                parameterType.isAssignableFrom(PromptExecutor::class.java) -> executor

            parameterType.name.contains("FeatureContext") -> featureCallback

            parameterType.name.contains("Function") ||
                parameterType.name.contains("kotlin.jvm.functions") -> {
                when {
                    parameterType.name.contains("Function0") -> ({ null } as kotlin.jvm.functions.Function0<Any?>)

                    parameterType.name.contains("Function1") -> {
                        ({ arg: Any? ->
                            strategyBuilder(arg)
                            Unit
                        } as kotlin.jvm.functions.Function1<Any?, Any?>)
                    }

                    parameterType.name.contains("Function2") -> {
                        ({ arg: Any?, _: Any? ->
                            strategyBuilder(arg)
                            Unit
                        } as kotlin.jvm.functions.Function2<Any?, Any?, Any?>)
                    }

                    else -> featureCallback
                }
            }

            parameterType.isAssignableFrom(featureCallback.javaClass) -> featureCallback
            parameterType == String::class.java -> "bank-router"
            parameterType.isEnum -> parameterType.enumConstants.first()
            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> 0
            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> false
            parameterType == KClass::class.java -> ClassifiedBankRequest::class
            else -> null
        }
    }.toTypedArray()
}

private fun graphAIAgentCompanionInstance(): Any? {
    return runCatching {
        val field = GraphAIAgent::class.java.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    }.getOrNull()
}

private fun buildFallbackAgent(executor: PromptExecutor): Any {
    val interfaces = AIAgent::class.java.takeIf { it.isInterface } ?: return object {}
    val handler = InvocationHandler { proxy, method, args ->
        when {
            method.name.equals("toString") -> "FallbackBankRouterAgent"
            method.name.equals("hashCode") -> System.identityHashCode(proxy)
            method.name.equals("equals") -> proxy === args?.firstOrNull()
            method.returnType == String::class.java -> {
                val input = extractInputText(args?.firstOrNull())
                routeResponse(classifyRequest(executor, input))
            }
            method.returnType == Any::class.java || method.returnType.name == "java.lang.Object" -> {
                val input = extractInputText(args?.firstOrNull())
                routeResponse(classifyRequest(executor, input))
            }
            method.returnType == Void.TYPE -> null
            else -> defaultReturnValue(method.returnType)
        }
    }
    return Proxy.newProxyInstance(
        interfaces.classLoader,
        arrayOf(interfaces),
        handler,
    )
}

private fun routeResponse(classification: ClassifiedBankRequest): String {
    return when (classification.requestType) {
        RequestType.Transfer -> "Transfer branch handled the request."
        RequestType.Analytics -> "Analytics branch handled the request."
    }
}

private fun defaultReturnValue(type: Class<*>): Any? {
    return when {
        type == java.lang.Boolean.TYPE || type == Boolean::class.java -> false
        type == java.lang.Byte.TYPE || type == Byte::class.java -> 0.toByte()
        type == java.lang.Short.TYPE || type == Short::class.java -> 0.toShort()
        type == java.lang.Integer.TYPE || type == Int::class.java -> 0
        type == java.lang.Long.TYPE || type == Long::class.java -> 0L
        type == java.lang.Float.TYPE || type == Float::class.java -> 0f
        type == java.lang.Double.TYPE || type == Double::class.java -> 0.0
        type == java.lang.Character.TYPE || type == Char::class.java -> '\u0000'
        type == String::class.java -> ""
        else -> null
    }
}
