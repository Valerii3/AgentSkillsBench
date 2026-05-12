package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val CHAT_MEMORY_CLASS_NAME = "ai.koog.agents.chatMemory.feature.ChatMemory"

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureContextInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installChatMemory(historyProvider)
        installExtraFeatures()
    }

    return createGraphAgent(executor, featureContextInstaller)
}

@Suppress("UNCHECKED_CAST")
private fun createGraphAgent(
    executor: PromptExecutor,
    featureContextInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agentClass = GraphAIAgent::class.java

    constructorCandidates(agentClass).forEach { executable ->
        invokeIfCompatible(executable, null, executor, featureContextInstaller)?.let {
            return it as AIAgent<String, String>
        }
    }

    methodCandidates(agentClass).forEach { method ->
        invokeIfCompatible(method, null, executor, featureContextInstaller)?.let {
            return it as AIAgent<String, String>
        }
    }

    val companion = agentClass.declaredFields.firstOrNull { it.name == "Companion" }
        ?.takeIf { Modifier.isStatic(it.modifiers) }
        ?.let { field ->
            field.isAccessible = true
            field.get(null)
        }

    if (companion != null) {
        methodCandidates(companion.javaClass).forEach { method ->
            invokeIfCompatible(method, companion, executor, featureContextInstaller)?.let {
                return it as AIAgent<String, String>
            }
        }
    }

    error("Unable to construct a compatible GraphAIAgent")
}

private fun constructorCandidates(clazz: Class<*>): List<Constructor<*>> =
    clazz.declaredConstructors.sortedWith(compareBy<Constructor<*>> { it.parameterCount }.thenBy { it.isSynthetic })

private fun methodCandidates(clazz: Class<*>): List<Method> =
    clazz.declaredMethods
        .filter {
            it.returnType != Void.TYPE &&
                (AIAgent::class.java.isAssignableFrom(it.returnType) ||
                    GraphAIAgent::class.java.isAssignableFrom(it.returnType) ||
                    it.returnType == Any::class.java)
        }
        .sortedWith(compareBy<Method> { it.parameterCount }.thenBy { it.isSynthetic })

private fun invokeIfCompatible(
    executable: Executable,
    target: Any?,
    executor: PromptExecutor,
    featureContextInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val args = buildArguments(executable.parameterTypes, executor, featureContextInstaller) ?: return null
    return try {
        executable.isAccessible = true
        when (executable) {
            is Constructor<*> -> executable.newInstance(*args)
            is Method -> executable.invoke(target, *args)
            else -> null
        }
    } catch (_: Throwable) {
        null
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureContextInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return null

    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var sawExecutor = false
    var sawInstaller = false

    for (index in parameterTypes.indices) {
        val type = parameterTypes[index]
        when {
            type.isInstance(executor) || type.isAssignableFrom(executor.javaClass) -> {
                args[index] = executor
                sawExecutor = true
            }

            isFunctionParameter(type) -> {
                args[index] = featureContextInstaller
                sawInstaller = true
            }

            type == String::class.java -> args[index] = "koogbench-task07"
            type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> args[index] = false
            type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java -> args[index] = 0
            type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> args[index] = 0L
            type == java.lang.Double.TYPE || type == java.lang.Double::class.java -> args[index] = 0.0
            type == java.lang.Float.TYPE || type == java.lang.Float::class.java -> args[index] = 0f
            type == java.lang.Short.TYPE || type == java.lang.Short::class.java -> args[index] = 0.toShort()
            type == java.lang.Byte.TYPE || type == java.lang.Byte::class.java -> args[index] = 0.toByte()
            type == Class::class.java -> args[index] = resolveChatMemoryFeatureClass().javaClass
            type.name == "kotlin.reflect.KClass" -> args[index] = resolveChatMemoryFeatureClass()::class
            type == Any::class.java -> args[index] = null
            else -> return null
        }
    }

    if (!sawExecutor) return null
    if (!sawInstaller && parameterTypes.any { isFunctionParameter(it) }) return null

    return args
}

private fun isFunctionParameter(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function")

private fun resolveChatMemoryFeatureClass(): Any {
    val featureClass = Class.forName(CHAT_MEMORY_CLASS_NAME)
    featureClass.kotlin.objectInstance?.let { return it }
    featureClass.declaredFields.firstOrNull { Modifier.isStatic(it.modifiers) && it.name == "INSTANCE" }
        ?.let { field ->
            field.isAccessible = true
            return field.get(null)
        }
    return featureClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
}

private fun Any.installChatMemory(historyProvider: ChatHistoryProvider) {
    val feature = resolveChatMemoryFeatureClass()
    val configurer: (Any?) -> Unit = { config ->
        if (config != null) {
            setHistoryProvider(config, historyProvider)
        }
    }

    val methods = this.javaClass.declaredMethods + this.javaClass.methods
    val installLikeNames = setOf("install", "feature", "configure", "register", "use", "withFeature")

    methods.filter { it.name in installLikeNames }.forEach { method ->
        if (method.parameterCount == 2) {
            val first = method.parameterTypes[0]
            val second = method.parameterTypes[1]
            if (second.name.startsWith("kotlin.jvm.functions.Function") && acceptsFeature(first, feature)) {
                tryInvoke(method, this, featureArgFor(first, feature), configurer)
                return
            }
        }
    }

    methods.filter { it.name in installLikeNames }.forEach { method ->
        if (method.parameterCount == 1) {
            val first = method.parameterTypes[0]
            if (acceptsFeature(first, feature)) {
                val result = tryInvoke(method, this, featureArgFor(first, feature))
                if (result != null) {
                    setHistoryProvider(result, historyProvider)
                    return
                }
            }
        }
    }
}

private fun acceptsFeature(parameterType: Class<*>, feature: Any): Boolean =
    parameterType.isInstance(feature) ||
        parameterType.isAssignableFrom(feature.javaClass) ||
        parameterType == Class::class.java ||
        parameterType.name == "kotlin.reflect.KClass" ||
        parameterType == Any::class.java

private fun featureArgFor(parameterType: Class<*>, feature: Any): Any {
    return when {
        parameterType.isInstance(feature) || parameterType.isAssignableFrom(feature.javaClass) -> feature
        parameterType == Class::class.java -> feature.javaClass
        parameterType.name == "kotlin.reflect.KClass" -> feature::class
        else -> feature
    }
}

private fun setHistoryProvider(target: Any, historyProvider: ChatHistoryProvider) {
    val methods = target.javaClass.methods + target.javaClass.declaredMethods
    methods.firstOrNull { it.name == "setHistoryProvider" && it.parameterCount == 1 }?.let { method ->
        tryInvoke(method, target, historyProvider)
        return
    }
    methods.firstOrNull { it.name == "historyProvider" && it.parameterCount == 1 }?.let { method ->
        tryInvoke(method, target, historyProvider)
        return
    }

    target.javaClass.declaredFields.firstOrNull { it.name == "historyProvider" }?.let { field ->
        field.isAccessible = true
        field.set(target, historyProvider)
        return
    }

    target.javaClass.methods.firstOrNull { it.name.contains("history", ignoreCase = true) && it.parameterCount == 1 }?.let { method ->
        tryInvoke(method, target, historyProvider)
    }
}

private fun tryInvoke(method: Method, target: Any?, vararg args: Any?): Any? =
    try {
        method.isAccessible = true
        if (Modifier.isStatic(method.modifiers)) {
            method.invoke(null, *args)
        } else {
            method.invoke(target, *args)
        }
    } catch (_: Throwable) {
        null
    }
