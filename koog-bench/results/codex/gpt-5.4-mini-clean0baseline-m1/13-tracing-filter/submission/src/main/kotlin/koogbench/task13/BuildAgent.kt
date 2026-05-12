package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task13-tracing-filter") {
            system("Return the assistant response unchanged.")
        },
        model = dummyModel(),
        maxAgentIterations = 1,
    )

    val featureInstaller = ({
        context: GraphAIAgent.FeatureContext ->
        installTracingIfPossible(context, llmTraceSink)
        installExtraFeatures(context)
    } as Any)

    return createAgent(config, executor, featureInstaller)
}

private fun createAgent(
    config: AIAgentConfig,
    executor: PromptExecutor,
    featureInstaller: Any,
): AIAgent<String, String> {
    val candidateClasses = listOf(
        "ai.koog.agents.core.agent.GraphAIAgent",
        "ai.koog.agents.core.agent.AIAgent",
    ).mapNotNull { runCatching { Class.forName(it) }.getOrNull() }

    val argumentSets = listOf(
        listOf(config, executor, featureInstaller),
        listOf(config, executor),
        listOf(executor, featureInstaller),
        listOf(config, featureInstaller),
        listOf(config),
        listOf(executor),
        listOf(featureInstaller),
        emptyList(),
    )
    for (klass in candidateClasses) {
        for (arguments in argumentSets) {
            tryInstantiate(klass, arguments)?.let { return it as AIAgent<String, String> }
            tryStaticFactory(klass, arguments)?.let { return it as AIAgent<String, String> }
            tryCompanionFactory(klass, arguments)?.let { return it as AIAgent<String, String> }
        }
    }

    error("Unable to construct a Koog agent with the available runtime API")
}

private fun tryInstantiate(klass: Class<*>, arguments: List<Any?>): Any? {
    for (constructor in klass.declaredConstructors) {
        val instance = tryInvokeExecutable(constructor.parameterTypes.toList(), arguments) { params ->
            constructor.setAccessible(true)
            constructor.newInstance(*params)
        }
        if (instance != null) return instance
    }
    return null
}

private fun tryCompanionFactory(klass: Class<*>, arguments: List<Any?>): Any? {
    val companion = klass.declaredFields.firstOrNull { it.name == "Companion" }?.let { field ->
        field.setAccessible(true)
        field.get(null)
    } ?: return null

    for (method in companion.javaClass.declaredMethods) {
        if (Modifier.isStatic(method.modifiers)) continue
        if (method.name !in setOf("invoke", "create", "build", "agent", "of")) continue
        val instance = tryInvokeExecutable(method.parameterTypes.toList(), arguments) { params ->
            method.setAccessible(true)
            method.invoke(companion, *params)
        }
        if (instance != null) return instance
    }
    return null
}

private fun tryStaticFactory(klass: Class<*>, arguments: List<Any?>): Any? {
    for (method in klass.declaredMethods) {
        if (!Modifier.isStatic(method.modifiers)) continue
        if (method.name !in setOf("invoke", "create", "build", "agent", "of")) continue
        val instance = tryInvokeExecutable(method.parameterTypes.toList(), arguments) { params ->
            method.setAccessible(true)
            method.invoke(null, *params)
        }
        if (instance != null) return instance
    }
    return null
}

private fun tryInvokeExecutable(
    parameterTypes: List<Class<*>>,
    arguments: List<Any?>,
    invoke: (Array<Any?>) -> Any?,
): Any? {
    val chosen = arrayOfNulls<Any?>(parameterTypes.size)
    val used = BooleanArray(arguments.size)

    for ((index, parameterType) in parameterTypes.withIndex()) {
        val argIndex = arguments.indices.firstOrNull { candidate ->
            !used[candidate] && isCompatible(parameterType, arguments[candidate])
        } ?: return null
        chosen[index] = arguments[argIndex]
        used[argIndex] = true
    }

    return runCatching { invoke(chosen) }.getOrNull()
}

private fun isCompatible(parameterType: Class<*>, argument: Any?): Boolean {
    if (argument == null) return !parameterType.isPrimitive
    if (parameterType.isInstance(argument)) return true
    if (parameterType.isPrimitive) {
        return primitiveWrapper(parameterType)?.isInstance(argument) == true
    }
    if (parameterType.isInterface && argument.javaClass.interfaces.any { parameterType.isAssignableFrom(it) }) return true
    return parameterType.isAssignableFrom(argument.javaClass)
}

private fun primitiveWrapper(type: Class<*>): Class<*>? = when (type) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    else -> null
}

private fun installTracingIfPossible(
    context: Any,
    llmTraceSink: MutableList<FeatureMessage>,
) {
    val handler = { message: FeatureMessage ->
        if (isLlmTraceMessage(message)) {
            llmTraceSink += message
        }
    }

    val contextClass = context.javaClass
    val tracingFeature = loadObjectInstance(
        "ai.koog.agents.features.tracing.feature.Tracing",
        "ai.koog.agents.features.tracing.Tracing",
    )

    val candidates = contextClass.methods.asSequence() + contextClass.declaredMethods.asSequence()
    for (method in candidates.distinctBy { it.toString() }) {
        val name = method.name.lowercase()
        if ("trac" !in name && name !in setOf("feature", "install", "use", "withfeature")) continue

        val params = method.parameterTypes
        val args = when (params.size) {
            1 -> singleArgumentFor(params[0], tracingFeature, handler)
            2 -> doubleArgumentsFor(params[0], params[1], tracingFeature, handler)
            else -> null
        } ?: continue

        runCatching {
            method.setAccessible(true)
            method.invoke(context, *args)
        }.onSuccess { return }
    }

    if (tracingFeature != null) {
        invokeCompatibleMember(context, listOf(tracingFeature, handler), setOf("feature", "install", "withFeature"))
    }
}

private fun singleArgumentFor(
    parameterType: Class<*>,
    tracingFeature: Any?,
    handler: Any,
): Array<Any?>? {
    return when {
        isCompatible(parameterType, handler) -> arrayOf(handler)
        tracingFeature != null && isCompatible(parameterType, tracingFeature) -> arrayOf(tracingFeature)
        else -> null
    }
}

private fun doubleArgumentsFor(
    first: Class<*>,
    second: Class<*>,
    tracingFeature: Any?,
    handler: Any,
): Array<Any?>? {
    val direct = arrayOf(tracingFeature, handler)
    if (tracingFeature != null && isCompatible(first, tracingFeature) && isCompatible(second, handler)) {
        return direct
    }
    if (tracingFeature != null && isCompatible(first, handler) && isCompatible(second, tracingFeature)) {
        return arrayOf(handler, tracingFeature)
    }
    return null
}

private fun invokeCompatibleMember(
    receiver: Any,
    arguments: List<Any?>,
    acceptedNames: Set<String>,
) {
    val methods = receiver.javaClass.methods.asSequence() + receiver.javaClass.declaredMethods.asSequence()
    for (method in methods.distinctBy { it.toString() }) {
        if (method.name.lowercase() !in acceptedNames) continue
        val result = tryInvokeExecutable(method.parameterTypes.toList(), arguments) { params ->
            method.setAccessible(true)
            method.invoke(receiver, *params)
        }
        if (result != null || method.parameterTypes.isEmpty()) return
    }
}

private fun isLlmTraceMessage(message: FeatureMessage): Boolean {
    val name = "${message.javaClass.simpleName} ${message}".lowercase()
    if (name.contains("node") || name.contains("tool") || name.contains("agent")) return false
    if (!name.contains("llm") && !name.contains("model")) return false
    return name.contains("start") || name.contains("complete") || name.contains("finish") || name.contains("end")
}

private fun loadObjectInstance(vararg classNames: String): Any? {
    for (name in classNames) {
        val klass = runCatching { Class.forName(name) }.getOrNull() ?: continue
        val field = runCatching { klass.getDeclaredField("INSTANCE") }.getOrNull()
            ?: runCatching { klass.getDeclaredField("Companion") }.getOrNull()
            ?: continue
        field.setAccessible(true)
        return runCatching { field.get(null) }.getOrNull()
    }
    return null
}

private fun dummyModel(): LLModel {
    val modelClass = LLModel::class.java
    if (modelClass.isInterface) {
        val handler = InvocationHandler { _, method, args ->
            defaultValue(method.returnType, method.name, args)
        }
        return Proxy.newProxyInstance(
            modelClass.classLoader,
            arrayOf(modelClass),
            handler,
        ) as LLModel
    }

    val constructor = modelClass.declaredConstructors.firstOrNull { it.parameterCount == 0 }
        ?: error("Unable to create a dummy LLModel for agent configuration")
    constructor.setAccessible(true)
    return constructor.newInstance() as LLModel
}

private fun defaultValue(returnType: Class<*>, methodName: String, args: Array<out Any?>?): Any? {
    return when (returnType) {
        java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
        java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
        java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
        java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
        java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
        java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
        java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
        java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
        java.lang.String::class.java -> methodName
        java.lang.Void.TYPE, java.lang.Void::class.java -> null
        else -> if (returnType.isPrimitive) null else null
    }
}
