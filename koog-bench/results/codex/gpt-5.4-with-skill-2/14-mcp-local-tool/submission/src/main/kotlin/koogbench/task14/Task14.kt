package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private val agentModel =
    LLModel(
        provider = LLMProvider.OpenAI,
        id = "local-mcp-tools",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Tools,
        ),
        contextLength = 128_000L,
        maxOutputTokens = 8_192L,
    )

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createMcpToolRegistry(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = agentModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt =
            "You are a helpful assistant. When a relevant tool is available, call it and use its result in the final answer.",
        maxIterations = 10,
        installFeatures = {
            installExtraFeatures()
        },
    )
}

private fun createMcpToolRegistry(process: Process): ToolRegistry {
    val providerClass = loadClass("ai.koog.agents.mcp.McpToolRegistryProvider")
    val providerInstance = providerClass.objectInstance()

    invokeNamed(providerClass, providerInstance, "fromProcess", process)?.let { return it as ToolRegistry }
    invokeNamed(providerClass, providerInstance, "fromRunningProcess", process)?.let { return it as ToolRegistry }

    val transport =
        invokeNamed(providerClass, providerInstance, "defaultStdioTransport", process)
            ?: invokeNamed(
                providerClass,
                providerInstance,
                "defaultStdioTransport",
                process.inputStream,
                process.outputStream,
            )
            ?: invokeNamed(
                providerClass,
                providerInstance,
                "stdioTransport",
                process,
            )
            ?: instantiateTransport(process)

    invokeNamed(providerClass, providerInstance, "fromTransport", transport)?.let { return it as ToolRegistry }

    val serverInfo = createServerInfo()
    invokeNamed(providerClass, providerInstance, "fromTransport", transport, serverInfo)?.let { return it as ToolRegistry }

    error("Unable to create MCP tool registry from the provided process.")
}

private fun instantiateTransport(process: Process): Any {
    val candidates =
        listOf(
            "ai.koog.agents.mcp.transport.StdioMcpTransport",
            "ai.koog.agents.mcp.transport.ProcessMcpTransport",
            "ai.koog.agents.mcp.transport.ProcessStdioTransport",
            "ai.koog.agents.mcp.transport.StdioTransport",
            "io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport",
            "io.modelcontextprotocol.kotlin.sdk.StdioClientTransport",
            "io.modelcontextprotocol.kotlin.sdk.transport.StdioClientTransport",
        )

    for (className in candidates) {
        val transportClass = runCatching { Class.forName(className) }.getOrNull() ?: continue
        instantiateTransportCandidate(transportClass, process)?.let { return it }
    }

    error("Unable to locate a compatible MCP stdio transport class.")
}

private fun instantiateTransportCandidate(transportClass: Class<*>, process: Process): Any? {
    val constructors = transportClass.declaredConstructors.sortedBy { it.parameterCount }
    for (constructor in constructors) {
        buildConstructorArgs(constructor, process)?.let { args ->
            constructor.isAccessible = true
            return runCatching { constructor.newInstance(*args) }.getOrNull()
        }
    }
    return null
}

private fun buildConstructorArgs(constructor: Constructor<*>, process: Process): Array<Any?>? {
    val args = arrayOfNulls<Any?>(constructor.parameterCount)
    for ((index, parameterType) in constructor.parameterTypes.withIndex()) {
        val value =
            when {
                Process::class.java.isAssignableFrom(parameterType) -> process
                InputStream::class.java.isAssignableFrom(parameterType) -> {
                    if (index == 0) process.inputStream else process.errorStream
                }
                OutputStream::class.java.isAssignableFrom(parameterType) -> process.outputStream
                parameterType == Boolean::class.javaPrimitiveType -> false
                Number::class.java.isAssignableFrom(parameterType) || parameterType.isPrimitive -> return null
                else -> null
            }
        args[index] = value
    }
    return args
}

private fun createServerInfo(): Any? {
    val serverInfoClass =
        runCatching { Class.forName("ai.koog.agents.mcp.metadata.McpServerInfo") }.getOrNull()
            ?: return null

    serverInfoClass.declaredConstructors
        .sortedBy { it.parameterCount }
        .forEach { constructor ->
            val args =
                when {
                    constructor.parameterCount == 0 -> emptyArray<Any?>()
                    constructor.parameterCount == 1 &&
                        constructor.parameterTypes[0] == String::class.java -> {
                        arrayOf("process://local-mcp")
                    }
                    else -> return@forEach
                }

            constructor.isAccessible = true
            runCatching { constructor.newInstance(*args) }.getOrNull()?.let { return it }
        }

    return null
}

private fun invokeNamed(
    owner: Class<*>,
    instance: Any?,
    methodName: String,
    vararg providedArgs: Any?,
): Any? {
    val methods = owner.methods + owner.declaredMethods
    methods
        .asSequence()
        .filter { it.name == methodName }
        .filterNot { isSuspendFunctionBridge(it) }
        .sortedBy { it.parameterCount }
        .forEach { method ->
            adaptArgs(method, providedArgs.toList())?.let { args ->
                method.isAccessible = true
                val target = if (Modifier.isStatic(method.modifiers)) null else instance
                runCatching { method.invoke(target, *args) }.getOrNull()?.let { return it }
            }
        }
    return null
}

private fun adaptArgs(method: Method, providedArgs: List<Any?>): Array<Any?>? {
    if (method.parameterCount == 0) {
        return if (providedArgs.isEmpty()) emptyArray() else null
    }

    val remaining = providedArgs.toMutableList()
    val resolved = arrayOfNulls<Any?>(method.parameterCount)

    for ((index, parameterType) in method.parameterTypes.withIndex()) {
        val matchIndex =
            remaining.indexOfFirst { arg ->
                arg == null || wrap(parameterType).isInstance(arg)
            }

        if (matchIndex >= 0) {
            resolved[index] = remaining.removeAt(matchIndex)
            continue
        }

        if (!parameterType.isPrimitive) {
            resolved[index] = null
            continue
        }

        return null
    }

    return if (remaining.isEmpty()) resolved else null
}

private fun wrap(type: Class<*>): Class<*> =
    when (type) {
        Boolean::class.javaPrimitiveType -> java.lang.Boolean::class.java
        Byte::class.javaPrimitiveType -> java.lang.Byte::class.java
        Short::class.javaPrimitiveType -> java.lang.Short::class.java
        Int::class.javaPrimitiveType -> java.lang.Integer::class.java
        Long::class.javaPrimitiveType -> java.lang.Long::class.java
        Float::class.javaPrimitiveType -> java.lang.Float::class.java
        Double::class.javaPrimitiveType -> java.lang.Double::class.java
        Char::class.javaPrimitiveType -> java.lang.Character::class.java
        else -> type
    }

private fun loadClass(name: String): Class<*> =
    Class.forName(name)

private fun Class<*>.objectInstance(): Any? =
    runCatching { getField("INSTANCE").get(null) }.getOrNull()

private fun isSuspendFunctionBridge(method: Method): Boolean =
    method.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation"
