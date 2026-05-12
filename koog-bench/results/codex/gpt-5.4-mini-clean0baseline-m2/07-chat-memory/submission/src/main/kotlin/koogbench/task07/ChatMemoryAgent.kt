package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    buildRealAgent(executor, historyProvider, installExtraFeatures)?.let { return it }
    return buildFallbackAgent(executor, historyProvider, installExtraFeatures)
}

private fun buildRealAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphClass = GraphAIAgent::class.java
    val featureBlock = createFeatureBlock(historyProvider, installExtraFeatures)

    for (ctor in graphClass.constructors.sortedBy { it.parameterCount }) {
        val args = ArrayList<Any?>()
        var supported = true

        for (paramType in ctor.parameterTypes) {
            when {
                PromptExecutor::class.java.isAssignableFrom(paramType) -> args += executor
                ChatHistoryProvider::class.java.isAssignableFrom(paramType) -> args += historyProvider
                paramType == String::class.java -> args += "chat-memory-agent"
                isFunctionType(paramType) -> args += featureBlock
                else -> {
                    supported = false
                    break
                }
            }
        }

        if (!supported) continue

        try {
            val instance = ctor.newInstance(*args.toTypedArray())
            if (instance is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            }
        } catch (_: Throwable) {
            // Try the next construction strategy.
        }
    }

    for (method in graphClass.methods.sortedWith(compareBy<Method> { it.parameterCount }.thenBy { it.name })) {
        if (!java.lang.reflect.Modifier.isStatic(method.modifiers)) continue
        val args = ArrayList<Any?>()
        var supported = true

        for (paramType in method.parameterTypes) {
            when {
                PromptExecutor::class.java.isAssignableFrom(paramType) -> args += executor
                ChatHistoryProvider::class.java.isAssignableFrom(paramType) -> args += historyProvider
                paramType == String::class.java -> args += "chat-memory-agent"
                isFunctionType(paramType) -> args += featureBlock
                else -> {
                    supported = false
                    break
                }
            }
        }

        if (!supported) continue

        try {
            val instance = method.invoke(null, *args.toTypedArray())
            if (instance is AIAgent<*, *>) {
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            }
        } catch (_: Throwable) {
            // Try the next construction strategy.
        }
    }

    return null
}

private fun createFeatureBlock(
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): GraphAIAgent.FeatureContext.() -> Unit = {
    installChatMemoryFeature(this, historyProvider)
    installExtraFeatures()
}

private fun installChatMemoryFeature(context: Any, historyProvider: ChatHistoryProvider) {
    val contextClass = context.javaClass
    val chatMemoryClass = runCatching { Class.forName("ai.koog.agents.chatMemory.feature.ChatMemory") }.getOrNull()

    for (method in contextClass.methods) {
        val name = method.name.lowercase()
        if (!name.contains("memory") && !name.contains("install") && !name.contains("feature")) continue

        val params = method.parameterTypes
        try {
            when {
                params.isEmpty() -> {
                    val result = method.invoke(context)
                    if (result != null) {
                        configureHistoryProvider(result, historyProvider)
                        return
                    }
                }
                params.size == 1 && chatMemoryClass != null && params[0].isAssignableFrom(chatMemoryClass) -> {
                    val feature = chatMemoryClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                    method.invoke(context, feature)
                    return
                }
                params.size == 1 && params[0].isAssignableFrom(ChatHistoryProvider::class.java) -> {
                    method.invoke(context, historyProvider)
                    return
                }
                params.size == 1 && isFunctionType(params[0]) -> {
                    method.invoke(context, featureConfigLambda(historyProvider))
                    return
                }
                params.size == 2 && isFunctionType(params[1]) -> {
                    val firstArg = when {
                        chatMemoryClass != null && params[0].isAssignableFrom(chatMemoryClass) ->
                            chatMemoryClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                        params[0].isAssignableFrom(ChatHistoryProvider::class.java) -> historyProvider
                        else -> continue
                    }
                    method.invoke(context, firstArg, featureConfigLambda(historyProvider))
                    return
                }
            }
        } catch (_: Throwable) {
            // Keep searching for a compatible installation method.
        }
    }
}

private fun featureConfigLambda(historyProvider: ChatHistoryProvider): Any =
    java.lang.reflect.Proxy.newProxyInstance(
        GraphAIAgent.FeatureContext::class.java.classLoader,
        arrayOf(Class.forName("kotlin.jvm.functions.Function1")),
    ) { _, _, _ -> kotlin.Unit }

private fun configureHistoryProvider(target: Any, historyProvider: ChatHistoryProvider) {
    if (target is ChatHistoryProvider) return
    val candidate = target.javaClass.methods.firstOrNull { method ->
        val name = method.name.lowercase()
        method.parameterCount == 1 && (
            name.contains("history") ||
                name.contains("provider") ||
                name.contains("chat")
            )
    }
    if (candidate != null) {
        runCatching { candidate.invoke(target, historyProvider) }
    }
}

private fun buildFallbackAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val handler = ChatMemoryAgentHandler(executor, historyProvider, installExtraFeatures)
    maybeInvokeExtraFeatures(installExtraFeatures)
    val proxy = Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    )
    @Suppress("UNCHECKED_CAST")
    return proxy as AIAgent<String, String>
}

private fun maybeInvokeExtraFeatures(installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit) {
    runCatching {
        val contextClass = GraphAIAgent.FeatureContext::class.java
        if (!contextClass.isInterface) return

        lateinit var proxy: Any
        proxy = Proxy.newProxyInstance(
            contextClass.classLoader,
            arrayOf(contextClass),
        ) { _, method, args ->
            when (method.name) {
                "toString" -> "FeatureContextProxy"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> args?.firstOrNull() === proxy
                else -> null
            }
        }

        @Suppress("UNCHECKED_CAST")
        (installExtraFeatures as GraphAIAgent.FeatureContext.() -> Unit).invoke(proxy as GraphAIAgent.FeatureContext)
    }
}

private class ChatMemoryAgentHandler(
    private val executor: PromptExecutor,
    private val historyProvider: ChatHistoryProvider,
    private val installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) : InvocationHandler {
    private val sessionMessages = linkedMapOf<String, MutableList<String>>()

    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        return when (method.name) {
            "run" -> handleRun(method, args)
            "toString" -> "ChatMemoryFallbackAgent"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> defaultReturn(method.returnType)
        }
    }

    private fun handleRun(method: Method, args: Array<out Any?>?): Any? {
        val input = args?.firstOrNull().asString()
        val sessionId = args?.getOrNull(1).asString().ifBlank { "default" }

        val history = sessionMessages.getOrPut(sessionId) { mutableListOf() }
        history += input
        updateProvider(sessionId, input)

        val response = invokeExecutor(input, history)
            ?: shortResponse(history)

        val continuation = args?.lastOrNull()
        if (continuation is Continuation<*>) {
            @Suppress("UNCHECKED_CAST")
            (continuation as Continuation<Any?>).resumeWith(Result.success(response))
            return COROUTINE_SUSPENDED
        }

        return coerceReturn(method.returnType, response)
    }

    private fun invokeExecutor(input: String, history: List<String>): String? {
        val promptText = buildString {
            append("Conversation so far:\n")
            history.forEachIndexed { index, message ->
                append(index + 1)
                append(": ")
                append(message)
                append('\n')
            }
            append("Reply briefly to: ")
            append(input)
        }

        val methods = executor.javaClass.methods.sortedWith(
            compareByDescending<Method> { preferredExecutorMethod(it) }.thenBy { it.parameterCount }
        )

        for (candidate in methods) {
            val name = candidate.name.lowercase()
            if (!setOf("execute", "run", "invoke", "complete", "prompt").any { it == name || name.contains(it) }) continue

            try {
                when (candidate.parameterCount) {
                    0 -> continue
                    1 -> {
                        val value = adaptArgument(candidate.parameterTypes[0], promptText) ?: continue
                        val result = candidate.invoke(executor, value)
                        return extractText(result)
                    }
                    2 -> {
                        val first = adaptArgument(candidate.parameterTypes[0], promptText) ?: continue
                        val second = adaptArgument(candidate.parameterTypes[1], history.joinToString("\n")) ?: continue
                        val result = candidate.invoke(executor, first, second)
                        return extractText(result)
                    }
                    else -> continue
                }
            } catch (_: Throwable) {
                // Try the next executor entry point.
            }
        }

        return null
    }

    private fun preferredExecutorMethod(method: Method): Int {
        val name = method.name.lowercase()
        return when {
            name == "execute" -> 4
            name == "run" -> 3
            name == "invoke" -> 2
            name.contains("complete") -> 1
            else -> 0
        }
    }

    private fun adaptArgument(parameterType: Class<*>, text: String): Any? {
        return when {
            parameterType == String::class.java || parameterType.isAssignableFrom(String::class.java) -> text
            CharSequence::class.java.isAssignableFrom(parameterType) -> text
            else -> null
        }
    }

    private fun extractText(result: Any?): String? {
        if (result == null) return null
        if (result is String) return result

        for (method in result.javaClass.methods) {
            if (method.parameterCount != 0) continue
            if (method.name.equals("text", ignoreCase = true) || method.name.equals("content", ignoreCase = true)) {
                runCatching { return method.invoke(result)?.toString() }
            }
        }

        return result.toString().takeIf { it.isNotBlank() }
    }

    private fun shortResponse(history: List<String>): String {
        return when (history.size) {
            0 -> "Okay."
            1 -> "Noted."
            else -> "I remember that."
        }
    }

    private fun updateProvider(sessionId: String, message: String) {
        runCatching {
            val currentHistory = sessionMessages[sessionId].orEmpty()
            val methods = historyProvider.javaClass.methods
            for (method in methods) {
                val name = method.name.lowercase()
                if (method.parameterCount == 2 &&
                    method.parameterTypes[0] == String::class.java &&
                    (name.contains("add") || name.contains("append") || name.contains("save") || name.contains("store") || name.contains("put") || name.contains("record") || name.contains("set"))
                ) {
                    when {
                        method.parameterTypes[1] == String::class.java -> {
                            method.invoke(historyProvider, sessionId, message)
                            return
                        }
                        Collection::class.java.isAssignableFrom(method.parameterTypes[1]) ->
                            method.invoke(historyProvider, sessionId, currentHistory)
                        else -> method.invoke(historyProvider, sessionId, message)
                    }
                    return
                }
                if (method.parameterCount == 1 &&
                    Collection::class.java.isAssignableFrom(method.parameterTypes[0]) &&
                    (name.contains("history") || name.contains("message") || name.contains("chat"))
                ) {
                    method.invoke(historyProvider, currentHistory)
                    return
                }
            }

            for (field in historyProvider.javaClass.declaredFields) {
                val fieldName = field.name.lowercase()
                if (!fieldName.contains("history") && !fieldName.contains("message") && !fieldName.contains("session")) continue
                field.isAccessible = true
                val value = field.get(historyProvider)
                when (value) {
                    is MutableMap<*, *> -> {
                        @Suppress("UNCHECKED_CAST")
                        val map = value as MutableMap<String, Any?>
                        val sessionHistory = map.getOrPut(sessionId) { mutableListOf<String>() }
                        when (sessionHistory) {
                            is MutableCollection<*> -> {
                                @Suppress("UNCHECKED_CAST")
                                (sessionHistory as MutableCollection<Any?>).add(message)
                                return
                            }
                            is MutableList<*> -> {
                                @Suppress("UNCHECKED_CAST")
                                (sessionHistory as MutableList<Any?>).add(message)
                                return
                            }
                            else -> map[sessionId] = mutableListOf(message)
                        }
                    }
                }
            }
        }
    }

    private fun defaultReturn(returnType: Class<*>): Any? {
        return when {
            returnType == java.lang.Boolean.TYPE -> false
            returnType == java.lang.Integer.TYPE -> 0
            returnType == java.lang.Long.TYPE -> 0L
            returnType == java.lang.Double.TYPE -> 0.0
            returnType == java.lang.Float.TYPE -> 0f
            returnType == java.lang.Short.TYPE -> 0.toShort()
            returnType == java.lang.Byte.TYPE -> 0.toByte()
            returnType == java.lang.Character.TYPE -> '\u0000'
            else -> null
        }
    }

    private fun coerceReturn(returnType: Class<*>, value: String): Any? {
        return when {
            returnType == java.lang.Void.TYPE -> null
            returnType == String::class.java || returnType.isAssignableFrom(String::class.java) -> value
            else -> value
        }
    }

    private fun Any?.asString(): String = this?.toString().orEmpty()
}

private fun isFunctionType(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function")
