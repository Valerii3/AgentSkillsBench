package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: (Any?) -> Unit = { context ->
        if (context != null) {
            installTracing(context, llmTraceSink)
            (context as? GraphAIAgent.FeatureContext)?.installExtraFeatures()
        }
    }

    return buildAgentReflectively(executor, featureInstaller)
}

private fun buildAgentReflectively(
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String> {
    val factoryCandidates = listOf(
        GraphAIAgent::class.java,
        loadClassOrNull("ai.koog.agents.core.agent.GraphAIAgentKt"),
        loadClassOrNull("ai.koog.agents.core.agent.AIAgentKt"),
        loadClassOrNull("ai.koog.agents.core.agent.AgentKt"),
    ).filterNotNull()

    for (candidate in factoryCandidates) {
        createFromConstructors(candidate, executor, featureInstaller)?.let { return it }
        createFromStaticFactories(candidate, executor, featureInstaller)?.let { return it }
        createFromCompanion(candidate, executor, featureInstaller)?.let { return it }
    }

    error("Unable to locate a Koog GraphAIAgent factory that accepts the provided executor")
}

private fun createFromConstructors(
    owner: Class<*>,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String>? {
    for (constructor in owner.constructors) {
        val args = buildArguments(constructor.parameterTypes, executor, featureInstaller) ?: continue
        val instance = runCatching { constructor.newInstance(*args) }.getOrNull() ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }
    return null
}

private fun createFromStaticFactories(
    owner: Class<*>,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String>? {
    for (method in owner.methods) {
        if (!Modifier.isStatic(method.modifiers)) continue
        if (!AIAgent::class.java.isAssignableFrom(method.returnType)) continue
        val args = buildArguments(method.parameterTypes, executor, featureInstaller) ?: continue
        val instance = runCatching { method.invoke(null, *args) }.getOrNull() ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }
    return null
}

private fun createFromCompanion(
    owner: Class<*>,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): AIAgent<String, String>? {
    val companionClass = owner.declaredClasses.firstOrNull { it.simpleName == "Companion" } ?: return null
    val companionInstance = runCatching {
        val field = owner.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    }.getOrNull() ?: return null

    for (method in companionClass.methods) {
        if (!AIAgent::class.java.isAssignableFrom(method.returnType)) continue
        val args = buildArguments(method.parameterTypes, executor, featureInstaller) ?: continue
        val instance = runCatching { method.invoke(companionInstance, *args) }.getOrNull() ?: continue
        if (instance is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }
    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, type) in parameterTypes.withIndex()) {
        args[index] = when {
            type == PromptExecutor::class.java || type.isAssignableFrom(executor.javaClass) -> executor
            isFunctionalInterface(type) -> proxyFor(type) { invocationArgs ->
                featureInstaller(invocationArgs.firstOrNull())
                null
            }
            type.name == "ai.koog.agents.core.agent.config.AIAgentConfig" -> createAgentConfig(executor)
            else -> return null
        }
        if (args[index] == null && !type.isPrimitive) {
            return null
        }
    }
    return args
}

private fun createAgentConfig(executor: PromptExecutor): Any? {
    val configClass = loadClassOrNull("ai.koog.agents.core.agent.config.AIAgentConfig") ?: return null

    for (constructor in configClass.constructors) {
        val args = arrayOfNulls<Any?>(constructor.parameterTypes.size)
        var ok = true
        for ((index, type) in constructor.parameterTypes.withIndex()) {
            args[index] = when {
                type == PromptExecutor::class.java || type.isAssignableFrom(executor.javaClass) -> executor
                type.isPrimitive -> primitiveDefault(type)
                !type.isPrimitive -> null
                else -> null
            }
            if (args[index] == null && type.isPrimitive) {
                ok = false
                break
            }
        }
        if (!ok) continue
        val instance = runCatching { constructor.newInstance(*args) }.getOrNull()
        if (instance != null) return instance
    }

    for (method in configClass.methods) {
        if (!Modifier.isStatic(method.modifiers)) continue
        val args = arrayOfNulls<Any?>(method.parameterTypes.size)
        var ok = true
        for ((index, type) in method.parameterTypes.withIndex()) {
            args[index] = when {
                type == PromptExecutor::class.java || type.isAssignableFrom(executor.javaClass) -> executor
                type.isPrimitive -> primitiveDefault(type)
                else -> null
            }
            if (args[index] == null && type.isPrimitive) {
                ok = false
                break
            }
        }
        if (!ok) continue
        val instance = runCatching { method.invoke(null, *args) }.getOrNull()
        if (instance != null) return instance
    }

    return null
}

private fun installTracing(context: Any, sink: MutableList<FeatureMessage>) {
    val methods = (context.javaClass.methods + context.javaClass.declaredMethods).distinctBy { it.toGenericString() }

    for (method in methods) {
        if (method.parameterCount == 0 || method.parameterCount > 2) continue
        val looksRelevant = method.name.contains("trace", ignoreCase = true) ||
            method.name.contains("trac", ignoreCase = true) ||
            method.parameterTypes.any { looksLikeTracingType(it) || isFunctionalInterface(it) }
        if (!looksRelevant) continue

        val args = arrayOfNulls<Any?>(method.parameterCount)
        var ok = true
        for ((index, type) in method.parameterTypes.withIndex()) {
            args[index] = when {
                isFunctionalInterface(type) -> createCallbackArgument(type, sink)
                looksLikeTracingType(type) -> instantiateTracingLikeObject(type, sink)
                else -> null
            }
            if (args[index] == null && !type.isPrimitive) {
                ok = false
                break
            }
        }
        if (!ok) continue

        val success = runCatching {
            method.isAccessible = true
            method.invoke(context, *args)
        }.isSuccess
        if (success) return
    }
}

private fun createCallbackArgument(
    parameterType: Class<*>,
    sink: MutableList<FeatureMessage>,
): Any? {
    if (!parameterType.isInterface) return null
    return proxyFor(parameterType) { args ->
        val candidate = args.firstOrNull()
        if (candidate is FeatureMessage && shouldKeepTraceMessage(candidate)) {
            sink += candidate
        }
        null
    }
}

private fun instantiateTracingLikeObject(type: Class<*>, sink: MutableList<FeatureMessage>): Any? {
    val singleton = runCatching { type.getField("INSTANCE").get(null) }.getOrNull()
        ?: runCatching {
            val field = type.getDeclaredField("Companion")
            field.isAccessible = true
            field.get(null)
        }.getOrNull()
        ?: runCatching { type.getDeclaredConstructor().newInstance() }.getOrNull()
        ?: return null

    configureTracingLikeObject(singleton, sink)
    return singleton
}

private fun configureTracingLikeObject(subject: Any, sink: MutableList<FeatureMessage>) {
    val methods = (subject.javaClass.methods + subject.javaClass.declaredMethods).distinctBy { it.toGenericString() }
    for (method in methods) {
        if (method.parameterCount != 1) continue
        val name = method.name.lowercase()
        if ("trace" !in name && "message" !in name && "event" !in name) continue
        val callback = createCallbackArgument(method.parameterTypes[0], sink) ?: continue
        runCatching {
            method.isAccessible = true
            method.invoke(subject, callback)
        }
    }
}

private fun shouldKeepTraceMessage(message: FeatureMessage): Boolean {
    val simpleName = message.javaClass.simpleName.lowercase()
    val text = message.toString().lowercase()
    val isLlm = simpleName.contains("llm") || text.contains("llm")
    val isStart = simpleName.contains("start") || simpleName.contains("starting") || text.contains("start") || text.contains("starting")
    val isCompleted = simpleName.contains("complete") || simpleName.contains("completed") || simpleName.contains("completion") ||
        text.contains("complete") || text.contains("completed") || text.contains("completion")
    return isLlm && (isStart || isCompleted)
}

private fun proxyFor(
    interfaceType: Class<*>,
    invoke: (Array<out Any?>) -> Any?,
): Any {
    require(interfaceType.isInterface) { "Expected an interface: ${interfaceType.name}" }
    return Proxy.newProxyInstance(interfaceType.classLoader, arrayOf(interfaceType)) { proxy, method, args ->
        when (method.name) {
            "equals" -> proxy === args?.firstOrNull()
            "hashCode" -> System.identityHashCode(proxy)
            "toString" -> "koogbench.task13.Proxy(${interfaceType.name})"
            else -> invoke(args ?: emptyArray())
        }
    }
}

private fun isFunctionalInterface(type: Class<*>): Boolean {
    if (!type.isInterface) return false
    if (type.name.startsWith("kotlin.jvm.functions.")) return true
    val abstractMethods = type.methods.count { Modifier.isAbstract(it.modifiers) && it.declaringClass != Any::class.java }
    return abstractMethods == 1
}

private fun looksLikeTracingType(type: Class<*>): Boolean {
    val name = type.name.lowercase()
    return "trace" in name || "tracing" in name
}

private fun loadClassOrNull(name: String): Class<*>? = runCatching { Class.forName(name) }.getOrNull()

private fun primitiveDefault(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE -> false
    java.lang.Byte.TYPE -> 0.toByte()
    java.lang.Short.TYPE -> 0.toShort()
    java.lang.Integer.TYPE -> 0
    java.lang.Long.TYPE -> 0L
    java.lang.Float.TYPE -> 0f
    java.lang.Double.TYPE -> 0.0
    java.lang.Character.TYPE -> '\u0000'
    else -> null
}
