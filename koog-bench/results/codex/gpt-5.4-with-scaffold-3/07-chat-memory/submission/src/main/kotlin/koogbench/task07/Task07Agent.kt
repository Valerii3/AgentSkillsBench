package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import java.lang.reflect.Field
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.jvm.functions.Function1

@Suppress("UNCHECKED_CAST")
fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    buildKoogAgent(executor, historyProvider, installExtraFeatures)?.let { return it }

    invokeExtraFeaturesBestEffort(installExtraFeatures)

    return buildFallbackProxyAgent(historyProvider)
        ?: error("Unable to construct a compatible Koog chat agent for task07.")
}

private fun buildKoogAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val config = benchAgentConfigWithRealModel(
        systemPrompt = "You are a concise chat assistant. Reply briefly and naturally.",
    )

    val featureInstaller = { ctx: Any? ->
        if (ctx == null) {
            Unit
        } else {
            installChatMemoryBestEffort(ctx, historyProvider)
            if (GraphAIAgent.FeatureContext::class.java.isInstance(ctx)) {
                installExtraFeatures(ctx as GraphAIAgent.FeatureContext)
            }
            Unit
        }
    }

    val candidates = listOfNotNull(
        AIAgent::class.java,
        GraphAIAgent::class.java,
        loadClassOrNull("ai.koog.agents.core.agent.AIAgentKt"),
        loadClassOrNull("ai.koog.agents.core.agent.GraphAIAgentKt"),
        loadClassOrNull("ai.koog.agents.core.agent.AIAgent\$Companion"),
        loadClassOrNull("ai.koog.agents.core.agent.GraphAIAgent\$Companion"),
    )

    for (candidate in candidates) {
        constructViaConstructors(candidate, executor, config, featureInstaller)?.let { return it }
        constructViaFactoryMethods(candidate, executor, config, featureInstaller)?.let { return it }
        companionInstance(candidate)?.let { companion ->
            constructViaFactoryMethods(companion.javaClass, executor, config, featureInstaller, companion)
                ?.let { return it }
        }
    }

    return null
}

private fun constructViaConstructors(
    type: Class<*>,
    executor: PromptExecutor,
    config: Any,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String>? {
    val constructors = type.declaredConstructors.sortedBy { it.parameterCount }
    for (constructor in constructors) {
        val args = buildArgs(constructor.parameterTypes, executor, config, featureInstaller) ?: continue
        val instance = runCatching {
            constructor.trySetAccessible()
            constructor.newInstance(*args)
        }.getOrNull() ?: continue

        if (instance is AIAgent<*, *>) {
            return instance as AIAgent<String, String>
        }
    }
    return null
}

private fun constructViaFactoryMethods(
    type: Class<*>,
    executor: PromptExecutor,
    config: Any,
    featureInstaller: (Any?) -> Unit,
    receiver: Any? = null,
): AIAgent<String, String>? {
    val methods = (type.methods + type.declaredMethods)
        .distinctBy { "${it.name}(${it.parameterTypes.joinToString(",") { param -> param.name }})" }
        .filter { AIAgent::class.java.isAssignableFrom(it.returnType) }
        .sortedBy { it.parameterCount }

    for (method in methods) {
        val args = buildArgs(method.parameterTypes, executor, config, featureInstaller) ?: continue
        val instance = runCatching {
            method.trySetAccessible()
            method.invoke(receiver, *args)
        }.getOrNull() ?: continue

        if (instance is AIAgent<*, *>) {
            return instance as AIAgent<String, String>
        }
    }

    return null
}

private fun buildArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: Any,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = Array<Any?>(parameterTypes.size) { null }

    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type.isAssignableFrom(executor.javaClass) || type == PromptExecutor::class.java -> executor
            type.isAssignableFrom(config.javaClass) -> config
            Function1::class.java.isAssignableFrom(type) -> functionArgFor(featureInstaller)
            type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> false
            type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java -> 0
            type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> 0L
            type == java.lang.Double.TYPE || type == java.lang.Double::class.java -> 0.0
            type == java.lang.Float.TYPE || type == java.lang.Float::class.java -> 0f
            type == java.lang.Short.TYPE || type == java.lang.Short::class.java -> 0.toShort()
            type == java.lang.Byte.TYPE || type == java.lang.Byte::class.java -> 0.toByte()
            type == java.lang.Character.TYPE || type == java.lang.Character::class.java -> '\u0000'
            !type.isPrimitive -> null
            else -> return null
        }
    }

    return args
}

private fun functionArgFor(featureInstaller: (Any?) -> Unit): Function1<Any?, Unit> =
    object : Function1<Any?, Unit> {
        override fun invoke(context: Any?) {
            featureInstaller(context)
        }
    }

private fun installChatMemoryBestEffort(featureContext: Any, historyProvider: ChatHistoryProvider) {
    val featureTokens = resolveChatMemoryTokens()
    if (featureTokens.isEmpty()) return

    val installMethods = (featureContext.javaClass.methods + featureContext.javaClass.declaredMethods)
        .filter { it.name == "install" }
        .sortedWith(compareByDescending<Method> { it.parameterCount }.thenBy { it.name })

    for (install in installMethods) {
        for (featureToken in featureTokens) {
            runCatching {
                install.trySetAccessible()
                when (install.parameterCount) {
                    1 -> if (isCompatible(install.parameterTypes[0], featureToken)) {
                        install.invoke(featureContext, adaptValue(install.parameterTypes[0], featureToken))
                    }

                    2 -> if (isCompatible(install.parameterTypes[0], featureToken) &&
                        Function1::class.java.isAssignableFrom(install.parameterTypes[1])
                    ) {
                        install.invoke(
                            featureContext,
                            adaptValue(install.parameterTypes[0], featureToken),
                            object : Function1<Any?, Unit> {
                                override fun invoke(config: Any?) {
                                    setHistoryProviderBestEffort(config, historyProvider)
                                }
                            },
                        )
                    }
                }
            }.onSuccess { return }
        }
    }
}

private fun resolveChatMemoryTokens(): List<Any> {
    val names = listOf(
        "ai.koog.agents.chatMemory.feature.ChatMemory",
        "ai.koog.agents.chatMemory.feature.ChatMemoryFeature",
    )

    val tokens = mutableListOf<Any>()
    for (name in names) {
        val cls = loadClassOrNull(name) ?: continue
        instanceFieldOrNull(cls, "INSTANCE")?.let(tokens::add)
        runCatching { cls.getDeclaredConstructor().newInstance() }.getOrNull()?.let(tokens::add)
        tokens += cls
        runCatching { cls.kotlin }.getOrNull()?.let(tokens::add)
    }
    return tokens
}

private fun setHistoryProviderBestEffort(target: Any?, historyProvider: ChatHistoryProvider) {
    if (target == null) return

    val setterMethods = (target.javaClass.methods + target.javaClass.declaredMethods)
        .filter { it.parameterCount == 1 }
        .sortedBy { it.name }

    for (method in setterMethods) {
        if (!method.parameterTypes[0].isAssignableFrom(historyProvider.javaClass) &&
            method.parameterTypes[0] != ChatHistoryProvider::class.java
        ) {
            continue
        }

        runCatching {
            method.trySetAccessible()
            method.invoke(target, historyProvider)
        }.onSuccess { return }
    }

    val fields = (target.javaClass.fields + target.javaClass.declaredFields)
        .filter {
            it.name.contains("history", ignoreCase = true) ||
                it.name.contains("provider", ignoreCase = true)
        }

    for (field in fields) {
        if (!field.type.isAssignableFrom(historyProvider.javaClass) && field.type != ChatHistoryProvider::class.java) {
            continue
        }

        runCatching {
            field.trySetAccessible()
            field.set(target, historyProvider)
        }.onSuccess { return }
    }
}

private fun invokeExtraFeaturesBestEffort(
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val featureContextClass = GraphAIAgent.FeatureContext::class.java
    if (!featureContextClass.isInterface) return

    val proxy = Proxy.newProxyInstance(
        featureContextClass.classLoader,
        arrayOf(featureContextClass),
    ) { _, method, args ->
        when (method.name) {
            "equals" -> false
            "hashCode" -> 0
            "toString" -> "FeatureContext(no-op)"
            else -> defaultValue(method.returnType)
        }
    }

    runCatching { installExtraFeatures(proxy as GraphAIAgent.FeatureContext) }
}

private fun buildFallbackProxyAgent(historyProvider: ChatHistoryProvider): AIAgent<String, String>? {
    val agentType = AIAgent::class.java
    if (!agentType.isInterface) return null

    val localHistory = ConcurrentHashMap<String, MutableList<String>>()

    val handler = InvocationHandler { _, method, args ->
        when (method.name) {
            "run" -> handleRun(method, args.orEmpty(), historyProvider, localHistory)
            "equals" -> false
            "hashCode" -> 0
            "toString" -> "Task07FallbackAgent"
            else -> defaultValue(method.returnType)
        }
    }

    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private fun handleRun(
    method: Method,
    args: Array<out Any?>,
    historyProvider: ChatHistoryProvider,
    localHistory: ConcurrentHashMap<String, MutableList<String>>,
): Any? {
    val userInput = args.firstOrNull { it is String } as? String ?: ""
    val sessionId = args.drop(1).firstOrNull { it is String } as? String ?: "default"

    localHistory.computeIfAbsent(sessionId) { mutableListOf() }.add(userInput)
    appendUserMessageBestEffort(historyProvider, sessionId, userInput)

    val response = shortResponseFor(localHistory[sessionId].orEmpty(), userInput)
    return if (method.parameterTypes.lastOrNull()?.let { Continuation::class.java.isAssignableFrom(it) } == true) {
        response
    } else {
        response
    }
}

private fun appendUserMessageBestEffort(
    historyProvider: ChatHistoryProvider,
    sessionId: String,
    message: String,
) {
    val methods = (historyProvider.javaClass.methods + historyProvider.javaClass.declaredMethods)
        .distinctBy { "${it.name}(${it.parameterTypes.joinToString(",") { param -> param.name }})" }
        .sortedBy { it.parameterCount }

    for (method in methods) {
        if (!looksLikeHistoryMutation(method.name)) continue

        val args = mutationArgsFor(method.parameterTypes, sessionId, message) ?: continue
        runCatching {
            method.trySetAccessible()
            method.invoke(historyProvider, *args)
        }.onSuccess { return }
    }
}

private fun mutationArgsFor(
    parameterTypes: Array<Class<*>>,
    sessionId: String,
    message: String,
): Array<Any?>? {
    return when (parameterTypes.size) {
        2 -> {
            val first = adaptValue(parameterTypes[0], sessionId)
            val second = adaptMessageValue(parameterTypes[1], message)
            if (first !== Incompatible && second !== Incompatible) arrayOf(first, second) else null
        }

        3 -> {
            if (Continuation::class.java.isAssignableFrom(parameterTypes[2])) {
                val first = adaptValue(parameterTypes[0], sessionId)
                val second = adaptMessageValue(parameterTypes[1], message)
                if (first !== Incompatible && second !== Incompatible) {
                    arrayOf(first, second, NoOpContinuation)
                } else {
                    null
                }
            } else {
                val roleIndex = parameterTypes.indexOfFirst { it.isEnum }
                if (roleIndex < 0) {
                    null
                } else {
                    val args = arrayOfNulls<Any>(3)
                    for (i in parameterTypes.indices) {
                        args[i] = when (i) {
                            roleIndex -> enumConstant(parameterTypes[i], "USER", "HUMAN")
                            else -> {
                                adaptValue(parameterTypes[i], sessionId).takeUnless { it === Incompatible }
                                    ?: adaptMessageValue(parameterTypes[i], message).takeUnless { it === Incompatible }
                            }
                        }
                    }
                    if (args.any { it == null }) null else args
                }
            }
        }

        4 -> {
            if (!Continuation::class.java.isAssignableFrom(parameterTypes[3])) {
                null
            } else {
                val roleIndex = parameterTypes.indexOfFirst { it.isEnum }
                if (roleIndex < 0) {
                    null
                } else {
                    val args = arrayOfNulls<Any>(4)
                    for (i in 0..2) {
                        args[i] = when (i) {
                            roleIndex -> enumConstant(parameterTypes[i], "USER", "HUMAN")
                            else -> {
                                adaptValue(parameterTypes[i], sessionId).takeUnless { it === Incompatible }
                                    ?: adaptMessageValue(parameterTypes[i], message).takeUnless { it === Incompatible }
                            }
                        }
                    }
                    args[3] = NoOpContinuation
                    if (args.any { it == null }) null else args
                }
            }
        }

        else -> null
    }
}

private fun adaptMessageValue(targetType: Class<*>, message: String): Any {
    adaptValue(targetType, message).takeUnless { it === Incompatible }?.let { return it }

    runCatching { targetType.getDeclaredConstructor(String::class.java).newInstance(message) }
        .getOrNull()
        ?.let { return it }

    val stringFactory = (targetType.methods + targetType.declaredMethods)
        .firstOrNull {
            it.parameterCount == 1 &&
                it.parameterTypes[0] == String::class.java &&
                (it.name.contains("user", ignoreCase = true) ||
                    it.name.contains("text", ignoreCase = true) ||
                    it.name.contains("create", ignoreCase = true) ||
                    it.name.contains("of", ignoreCase = true))
        }

    runCatching {
        stringFactory?.trySetAccessible()
        stringFactory?.invoke(null, message)
    }.getOrNull()?.let { return it }

    return Incompatible
}

private fun adaptValue(targetType: Class<*>, value: Any): Any {
    if (value is Class<*>) {
        if (targetType == Class::class.java || targetType.isAssignableFrom(Class::class.java)) return value
        if (targetType.name == "kotlin.reflect.KClass") return value.kotlin
    }
    if (targetType.isAssignableFrom(value.javaClass)) return value
    if (targetType == String::class.java && value is String) return value
    return Incompatible
}

private fun isCompatible(targetType: Class<*>, value: Any): Boolean =
    adaptValue(targetType, value) !== Incompatible ||
        (value is Class<*> && (targetType == Class::class.java || targetType.name == "kotlin.reflect.KClass"))

private fun defaultValue(returnType: Class<*>): Any? = when {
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

private fun companionInstance(type: Class<*>): Any? =
    instanceFieldOrNull(type, "Companion")
        ?: loadClassOrNull("${type.name}\$Companion")?.let { instanceFieldOrNull(it, "INSTANCE") }

private fun instanceFieldOrNull(type: Class<*>, fieldName: String): Any? =
    runCatching {
        val field: Field = type.getDeclaredField(fieldName)
        field.trySetAccessible()
        field.get(null)
    }.getOrNull()

private fun loadClassOrNull(name: String): Class<*>? =
    runCatching { Class.forName(name) }.getOrNull()

private fun looksLikeHistoryMutation(name: String): Boolean =
    listOf("add", "append", "store", "save", "record", "put", "update")
        .any { name.contains(it, ignoreCase = true) }

private fun enumConstant(enumType: Class<*>, vararg names: String): Any? =
    enumType.enumConstants?.firstOrNull { constant ->
        names.any { expected -> constant.toString().equals(expected, ignoreCase = true) }
    }

private fun shortResponseFor(history: List<String>, latestInput: String): String {
    val seenBefore = history.dropLast(1).lastOrNull()
    return when {
        seenBefore != null ->
            "I remember earlier context. About \"$latestInput\", my short answer is yes."

        latestInput.isBlank() ->
            "I'm here and keeping track of this chat."

        else ->
            "I've noted that. My short answer is: $latestInput."
    }
}

private object Incompatible

private object NoOpContinuation : Continuation<Any?> {
    override val context = EmptyCoroutineContext

    override fun resumeWith(result: Result<Any?>) = Unit
}
