package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.lang.reflect.Method
import java.nio.charset.StandardCharsets

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = buildMcpToolRegistry(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun buildMcpToolRegistry(process: Process): ToolRegistry {
    val providerClass = loadClassOrNull("ai.koog.agents.mcp.McpToolRegistryProvider")
        ?: return ToolRegistry.EMPTY

    val serverInfo = buildServerInfo(process)
    val providerInstance = singletonInstance(providerClass)

    invokeProviderFactory(providerClass, providerInstance, "fromProcess", process, serverInfo)?.let { return it }
    invokeProviderFactory(providerClass, providerInstance, "fromProcess", process)?.let { return it }

    createTransport(providerClass, providerInstance, process)?.let { transport ->
        invokeProviderFactory(providerClass, providerInstance, "fromTransport", transport, serverInfo)?.let {
            return it
        }
        invokeProviderFactory(providerClass, providerInstance, "fromTransport", transport)?.let { return it }
    }

    invokeProviderFactory(providerClass, providerInstance, "fromClient", process, serverInfo)?.let { return it }
    invokeProviderFactory(providerClass, providerInstance, "fromClient", process)?.let { return it }

    invokeProviderFactory(providerClass, providerInstance, "fromTransport", process, serverInfo)?.let { return it }
    invokeProviderFactory(providerClass, providerInstance, "fromTransport", process)?.let { return it }

    return ToolRegistry.EMPTY
}

private fun buildServerInfo(process: Process): Any? {
    val serverInfoClass = loadClassOrNull("ai.koog.agents.mcp.metadata.McpServerInfo") ?: return null

    for (constructor in serverInfoClass.constructors) {
        if (constructor.parameterTypes.any { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" }) continue
        val args = buildArguments(constructor.parameterTypes, process)
        if (args != null) {
            return runCatching { constructor.newInstance(*args) }.getOrNull()
        }
    }

    return null
}

private fun createTransport(providerClass: Class<*>, providerInstance: Any?, process: Process): Any? {
    val factoryNames = listOf(
        "defaultStdioTransport",
        "stdioTransport",
        "createStdioTransport",
        "defaultTransport",
        "processTransport",
    )

    for (factoryName in factoryNames) {
        invokeAny(providerClass, providerInstance, factoryName, process)?.let { return it }
    }

    val transportClassNames = listOf(
        "ai.koog.agents.mcp.transport.StdioTransport",
        "ai.koog.agents.mcp.transport.McpStdioTransport",
        "ai.koog.agents.mcp.transport.ProcessStdioTransport",
        "ai.koog.agents.mcp.transport.ProcessTransport",
    )

    for (className in transportClassNames) {
        val transportClass = loadClassOrNull(className) ?: continue
        for (constructor in transportClass.constructors) {
            if (constructor.parameterTypes.any { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" }) continue
            val args = buildArguments(constructor.parameterTypes, process)
            if (args != null) {
                val transport = runCatching { constructor.newInstance(*args) }.getOrNull()
                if (transport != null) return transport
            }
        }
    }

    return null
}

private fun invokeProviderFactory(
    providerClass: Class<*>,
    providerInstance: Any?,
    methodName: String,
    vararg args: Any?,
): ToolRegistry? {
    return invokeAny(providerClass, providerInstance, methodName, *args) as? ToolRegistry
}

private fun invokeAny(
    providerClass: Class<*>,
    providerInstance: Any?,
    methodName: String,
    vararg args: Any?,
): Any? {
    val candidateMethods = buildList {
        addAll(providerClass.methods.filter { it.name == methodName })
        providerInstance?.let { addAll(it.javaClass.methods.filter { it.name == methodName }) }
    }.distinctBy { methodSignature(it) }

    for (method in candidateMethods) {
        if (!isCompatible(method.parameterTypes, args)) continue
        val target = if (java.lang.reflect.Modifier.isStatic(method.modifiers)) null else providerInstance
        if (!java.lang.reflect.Modifier.isStatic(method.modifiers) && target == null) continue
        return runCatching { method.invoke(target, *args) }.getOrNull()
    }

    return null
}

private fun methodSignature(method: Method): String =
    buildString {
        append(method.name)
        append('(')
        append(method.parameterTypes.joinToString(",") { it.name })
        append(')')
    }

private fun singletonInstance(clazz: Class<*>): Any? =
    runCatching { clazz.getField("INSTANCE").get(null) }.getOrNull()

private fun loadClassOrNull(name: String): Class<*>? =
    runCatching { Class.forName(name) }.getOrNull()

private fun buildArguments(parameterTypes: Array<Class<*>>, process: Process): Array<Any?>? {
    val values = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        val argument = defaultArgumentFor(parameterType, process)
        if (argument == null && parameterType.isPrimitive) return null
        values += argument
    }
    return values.toTypedArray()
}

private fun defaultArgumentFor(type: Class<*>, process: Process): Any? = when {
    type.isAssignableFrom(Process::class.java) -> process
    type.isAssignableFrom(process.inputStream.javaClass) -> process.inputStream
    type.isAssignableFrom(process.outputStream.javaClass) -> process.outputStream
    type == java.io.InputStream::class.java -> process.inputStream
    type == java.io.OutputStream::class.java -> process.outputStream
    type == java.io.Reader::class.java -> BufferedReader(InputStreamReader(process.inputStream, StandardCharsets.UTF_8))
    type == java.io.Writer::class.java -> BufferedWriter(OutputStreamWriter(process.outputStream, StandardCharsets.UTF_8))
    type == String::class.java -> "stdio-local"
    type == java.lang.Boolean.TYPE || type == java.lang.Boolean::class.java -> false
    type == java.lang.Integer.TYPE || type == java.lang.Integer::class.java -> 0
    type == java.lang.Long.TYPE || type == java.lang.Long::class.java -> 0L
    type == java.lang.Double.TYPE || type == java.lang.Double::class.java -> 0.0
    type == java.lang.Float.TYPE || type == java.lang.Float::class.java -> 0f
    type == java.lang.Short.TYPE || type == java.lang.Short::class.java -> 0.toShort()
    type == java.lang.Byte.TYPE || type == java.lang.Byte::class.java -> 0.toByte()
    type == java.nio.charset.Charset::class.java -> StandardCharsets.UTF_8
    type == List::class.java || type == Collection::class.java || type == Set::class.java -> emptyList<Any>()
    type == Map::class.java -> emptyMap<Any, Any>()
    type.isEnum -> type.enumConstants.firstOrNull()
    !type.isPrimitive -> null
    else -> null
}

private fun isCompatible(parameterTypes: Array<Class<*>>, args: Array<out Any?>): Boolean {
    if (parameterTypes.size != args.size) return false

    for ((parameterType, arg) in parameterTypes.zip(args)) {
        if (arg == null) {
            if (parameterType.isPrimitive) return false
            continue
        }

        val boxedParameterType = parameterType.boxedType()
        if (!boxedParameterType.isAssignableFrom(arg.javaClass)) return false
    }

    return true
}

private fun Class<*>.boxedType(): Class<*> = when (this) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    else -> this
}
