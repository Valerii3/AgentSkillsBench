package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

private const val GRAPH_AGENT_CLASS = "ai.koog.agents.core.agent.GraphAIAgent"
private const val CHAT_MEMORY_CLASS = "ai.koog.agents.chatMemory.feature.ChatMemory"

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installChatMemory(historyProvider)
        installExtraFeatures()
    }

    return createGraphAgent(executor, featureInstaller)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphAgentClass = Class.forName(GRAPH_AGENT_CLASS)
    val featureLambda = features

    // Prefer direct constructors first; fall back to synthetic Kotlin default constructors if needed.
    (graphAgentClass.constructors + graphAgentClass.declaredConstructors)
        .asSequence()
        .mapNotNull { constructor ->
            val instance = tryInvokeConstructor(constructor, executor, featureLambda)
            instance as? AIAgent<String, String>
        }
        .firstOrNull()
        ?.let { return it }

    val companion = runCatching {
        graphAgentClass.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
    }
        .getOrNull()

    if (companion != null) {
        (companion.javaClass.methods + companion.javaClass.declaredMethods)
            .asSequence()
            .filter { it.name in setOf("invoke", "create", "build", "graphAIAgent") }
            .mapNotNull { method ->
                val instance = tryInvokeMethod(method, companion, executor, featureLambda)
                instance as? AIAgent<String, String>
            }
            .firstOrNull()
            ?.let { return it }
    }

    val packagePrefix = "ai.koog.agents.core.agent"
    val candidates = loadClassesFromPackage(packagePrefix)
    for (candidate in candidates) {
        candidate.methods
            .asSequence()
            .filter { it.name in setOf("graphAIAgent", "create", "build", "invoke") }
            .mapNotNull { method ->
                val instance = tryInvokeMethod(method, resolveMethodTarget(method), executor, featureLambda)
                instance as? AIAgent<String, String>
            }
            .firstOrNull()
            ?.let { return it }
    }

    error("Unable to construct GraphAIAgent from $GRAPH_AGENT_CLASS")
}

private fun GraphAIAgent.FeatureContext.installChatMemory(historyProvider: ChatHistoryProvider) {
    val feature = instantiateChatMemory(historyProvider)
    invokeFeatureInstall(this, feature)
}

private fun instantiateChatMemory(historyProvider: ChatHistoryProvider): Any {
    val chatMemoryClass = Class.forName(CHAT_MEMORY_CLASS)

    (chatMemoryClass.constructors + chatMemoryClass.declaredConstructors)
        .asSequence()
        .mapNotNull { constructor ->
            val instance = tryInvokeConstructor(constructor, historyProvider)
            if (instance != null) instance else null
        }
        .firstOrNull()
        ?.let { return it }

    (chatMemoryClass.methods + chatMemoryClass.declaredMethods)
        .asSequence()
        .filter { it.name in setOf("invoke", "create", "build", "chatMemory") }
        .mapNotNull { method ->
            tryInvokeMethod(method, resolveMethodTarget(method), historyProvider)
        }
        .firstOrNull()
        ?.let { return it }

    error("Unable to construct ChatMemory from $CHAT_MEMORY_CLASS")
}

private fun invokeFeatureInstall(context: Any, feature: Any) {
    val methods = context.javaClass.methods + context.javaClass.declaredMethods
    val candidates = methods.asSequence()
        .filter { it.parameterCount == 1 }
        .filter { it.name in setOf("install", "installFeature", "addFeature", "feature") }
        .sortedBy {
            when (it.name) {
                "install" -> 0
                "installFeature" -> 1
                "addFeature" -> 2
                else -> 3
            }
        }

    for (method in candidates) {
        val paramType = method.parameterTypes[0]
        if (paramType.isAssignableFrom(feature.javaClass) || paramType == Any::class.java) {
            method.isAccessible = true
            method.invoke(context, feature)
            return
        }
    }

    error("Unable to install feature ${feature.javaClass.name} on ${context.javaClass.name}")
}

private fun tryInvokeConstructor(constructor: java.lang.reflect.Constructor<*>, vararg provided: Any?): Any? {
    val params = constructor.parameterTypes
    val args = arrayOfNulls<Any?>(params.size)
    val used = BooleanArray(params.size)
    val providedList = provided.toMutableList()
    val hasKotlinDefaultMarker = params.any { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" }
    val maskIndex = params.indexOfLast { it == Int::class.javaPrimitiveType }

    for (index in params.indices) {
        val paramType = params[index]
        if (paramType.name == "kotlin.jvm.internal.DefaultConstructorMarker") {
            args[index] = null
            used[index] = true
            continue
        }
        if (paramType == Int::class.javaPrimitiveType) {
            if (hasKotlinDefaultMarker) {
                args[index] = 0
                used[index] = true
            }
            continue
        }

        val matchIndex = providedList.indexOfFirst { value ->
            value != null && paramType.isAssignableFrom(value.javaClass)
        }
        if (matchIndex >= 0) {
            val value = providedList.removeAt(matchIndex)
            args[index] = value
            used[index] = true
        }
    }

    val unmatchedValueParams = params.indices.filterNot { used[it] }
        .filter { params[it].name != "kotlin.jvm.internal.DefaultConstructorMarker" && params[it] != Int::class.javaPrimitiveType }

    if (unmatchedValueParams.isNotEmpty()) {
        if (!hasKotlinDefaultMarker) return null
        var mask = 0
        unmatchedValueParams.forEach { index ->
            mask = mask or (1 shl index)
        }
        if (maskIndex >= 0) {
            args[maskIndex] = mask
            used[maskIndex] = true
        }
        for (index in unmatchedValueParams) {
            args[index] = null
        }
    }

    return try {
        constructor.isAccessible = true
        constructor.newInstance(*args)
    } catch (_: Throwable) {
        null
    }
}

private fun tryInvokeMethod(method: java.lang.reflect.Method, target: Any?, vararg provided: Any?): Any? {
    val params = method.parameterTypes
    if (params.size != provided.size && provided.isNotEmpty()) {
        // Best-effort matching below.
    }

    val args = arrayOfNulls<Any?>(params.size)
    val providedList = provided.toMutableList()

    for (index in params.indices) {
        val paramType = params[index]
        val matchIndex = providedList.indexOfFirst { value ->
            value != null && paramType.isAssignableFrom(value.javaClass)
        }
        if (matchIndex >= 0) {
            args[index] = providedList.removeAt(matchIndex)
        } else if (!paramType.isPrimitive) {
            args[index] = null
        } else {
            return null
        }
    }

    return try {
        method.isAccessible = true
        method.invoke(target, *args)
    } catch (_: Throwable) {
        null
    }
}

private fun resolveMethodTarget(method: java.lang.reflect.Method): Any? {
    if (java.lang.reflect.Modifier.isStatic(method.modifiers)) return null

    val declaringClass = method.declaringClass
    runCatching {
        declaringClass.getDeclaredField("INSTANCE").apply { isAccessible = true }.get(null)
    }.getOrNull()?.let { return it }
    runCatching {
        declaringClass.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
    }.getOrNull()?.let { return it }

    return null
}

private fun loadClassesFromPackage(packageName: String): List<Class<*>> {
    val path = packageName.replace('.', '/')
    val loader = Thread.currentThread().contextClassLoader ?: ClassLoader.getSystemClassLoader()
    val resources = loader.getResources(path).toList()
    val classes = mutableListOf<Class<*>>()

    for (resource in resources) {
        val protocol = resource.protocol
        if (protocol == "file") {
            val file = java.io.File(resource.toURI())
            file.listFiles { f -> f.extension == "class" }?.forEach { classFile ->
                val name = classFile.nameWithoutExtension
                runCatching { classes += Class.forName("$packageName.$name") }
            }
        } else if (protocol == "jar") {
            val connection = resource.openConnection() as java.net.JarURLConnection
            val entries = connection.jarFile.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                if (!entry.isDirectory && entry.name.startsWith(path) && entry.name.endsWith(".class")) {
                    val className = entry.name.removeSuffix(".class").replace('/', '.')
                    runCatching { classes += Class.forName(className) }
                }
            }
        }
    }

    return classes
}

private fun java.util.Enumeration<java.net.URL>.toList(): List<java.net.URL> {
    val result = mutableListOf<java.net.URL>()
    while (hasMoreElements()) {
        result += nextElement()
    }
    return result
}
