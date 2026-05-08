package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.URI
import java.net.URL
import java.nio.charset.Charset
import java.time.Duration
import java.util.concurrent.Executor
import kotlinx.coroutines.CoroutineScope
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.suspendCoroutine

private const val SYSTEM_PROMPT =
    "Use the available tools whenever they help answer the user accurately."

private const val LOCAL_SERVER_URL = "stdio://local-mcp"
private const val LOCAL_SERVER_NAME = "local-mcp"
private const val LOCAL_SERVER_VERSION = "0.0.0"

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryFactory.create(stdioMcpProcess)
    val agentConfig = AIAgentConfig(
        prompt = prompt("task14-local-mcp") {
            system(SYSTEM_PROMPT)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
    ) {
        (this as GraphAIAgent.FeatureContext).installExtraFeatures()
    }
}

private object McpToolRegistryFactory {
    private data class ReflectionHost(val type: Class<*>, val receiver: Any?)

    private val transportClassNames = listOf(
        "ai.koog.agents.mcp.transport.ProcessStdioTransport",
        "ai.koog.agents.mcp.transport.ProcessMcpTransport",
        "ai.koog.agents.mcp.transport.StdioMcpTransport",
        "ai.koog.agents.mcp.transport.StdioTransport",
        "ai.koog.agents.mcp.StdioMcpTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.ProcessStdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.StdioMcpTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.StdioTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.transport.StdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.stdio.StdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.transport.StdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.transport.StdioTransport",
        "io.modelcontextprotocol.kotlin.sdk.StdioClientTransport",
    )

    suspend fun create(process: Process): ToolRegistry {
        val providerClass = Class.forName("ai.koog.agents.mcp.McpToolRegistryProvider")
        val hosts = reflectionHosts(providerClass)
        var lastFailure: Throwable? = null

        directRegistryFromProcess(hosts, process) { lastFailure = it }?.let { return it }

        val transportOrRegistry = transportFromProvider(hosts, process) { lastFailure = it }
            ?: transportFromClassCandidates(process) { lastFailure = it }
            ?: throw IllegalStateException(
                "Unable to create a Koog MCP stdio transport from the provided process.",
                lastFailure,
            )

        if (transportOrRegistry is ToolRegistry) {
            return transportOrRegistry
        }

        registryFromTransport(hosts, transportOrRegistry) { lastFailure = it }?.let { return it }

        throw IllegalStateException(
            "Unable to create a Koog MCP tool registry from the provided stdio process.",
            lastFailure,
        )
    }

    private suspend fun directRegistryFromProcess(
        hosts: List<ReflectionHost>,
        process: Process,
        onFailure: (Throwable) -> Unit,
    ): ToolRegistry? {
        val preferredNames = listOf(
            "fromProcess",
            "fromStdioProcess",
            "fromStdio",
            "fromStreams",
            "fromTransport",
        )

        for (host in hosts) {
            val candidates = host.methods()
                .filter { it.name.startsWith("from") }
                .filter { it.matchesAnyName(preferredNames) || it.hasAnyParameter(Process::class.java, InputStream::class.java, OutputStream::class.java) }
                .filter { it.hasAnyParameter(Process::class.java, InputStream::class.java, OutputStream::class.java) }
                .sortedWith(compareBy({ preferredNames.indexOrLast(it.name) }, { it.logicalParameterCount() }))

            for (method in candidates) {
                when (val result = tryInvoke(host, method, process = process, subject = null, onFailure = onFailure)) {
                    is ToolRegistry -> return result
                    else -> Unit
                }
            }
        }

        return null
    }

    private suspend fun transportFromProvider(
        hosts: List<ReflectionHost>,
        process: Process,
        onFailure: (Throwable) -> Unit,
    ): Any? {
        val preferredNames = listOf(
            "defaultStdioTransport",
            "stdioTransport",
            "createStdioTransport",
            "transportFromProcess",
            "createTransport",
        )

        for (host in hosts) {
            val candidates = host.methods()
                .filter { it.name.contains("transport", ignoreCase = true) || it.name.contains("stdio", ignoreCase = true) }
                .filter { it.hasAnyParameter(Process::class.java, InputStream::class.java, OutputStream::class.java) }
                .sortedWith(compareBy({ preferredNames.indexOrLast(it.name) }, { it.logicalParameterCount() }))

            for (method in candidates) {
                val result = tryInvoke(host, method, process = process, subject = null, onFailure = onFailure) ?: continue
                if (result is ToolRegistry) return result
                return result
            }
        }

        return null
    }

    private suspend fun transportFromClassCandidates(
        process: Process,
        onFailure: (Throwable) -> Unit,
    ): Any? {
        for (className in transportClassNames) {
            val transportClass = runCatching { Class.forName(className) }.getOrNull() ?: continue
            instantiateTransport(transportClass, process, onFailure)?.let { return it }
        }

        return null
    }

    private suspend fun instantiateTransport(
        transportClass: Class<*>,
        process: Process,
        onFailure: (Throwable) -> Unit,
    ): Any? {
        val constructors = transportClass.declaredConstructors
            .filterNot { it.isSynthetic || it.hasDefaultMarker() }
            .sortedBy { it.parameterCount }

        for (constructor in constructors) {
            val arguments = buildArguments(constructor.parameterTypes, process, null, onFailure) ?: continue
            val result = runCatching {
                constructor.isAccessible = true
                constructor.newInstance(*arguments)
            }.getOrElse {
                onFailure(unwrapFailure(it))
                null
            }

            if (result != null) return result
        }

        val preferredFactoryNames = listOf("fromProcess", "create", "of", "invoke")
        for (host in reflectionHosts(transportClass)) {
            val candidates = host.methods()
                .filter { it.name in preferredFactoryNames }
                .sortedWith(compareBy({ preferredFactoryNames.indexOf(it.name) }, { it.logicalParameterCount() }))

            for (method in candidates) {
                val result = tryInvoke(host, method, process = process, subject = null, onFailure = onFailure)
                if (result != null) return result
            }
        }

        return null
    }

    private suspend fun registryFromTransport(
        hosts: List<ReflectionHost>,
        transport: Any,
        onFailure: (Throwable) -> Unit,
    ): ToolRegistry? {
        val preferredNames = listOf("fromTransport", "fromClient", "fromConnection")

        for (host in hosts) {
            val candidates = host.methods()
                .filter { it.name.startsWith("from") || it.name.contains("transport", ignoreCase = true) || it.name.contains("client", ignoreCase = true) }
                .filter { it.matchesAnyName(preferredNames) || it.hasAnyParameter(transport.javaClass) }
                .sortedWith(compareBy({ preferredNames.indexOrLast(it.name) }, { it.logicalParameterCount() }))

            for (method in candidates) {
                when (val result = tryInvoke(host, method, process = null, subject = transport, onFailure = onFailure)) {
                    is ToolRegistry -> return result
                    else -> Unit
                }
            }
        }

        return null
    }

    private suspend fun tryInvoke(
        host: ReflectionHost,
        method: Method,
        process: Process?,
        subject: Any?,
        onFailure: (Throwable) -> Unit,
    ): Any? {
        if (method.isSynthetic || method.name.endsWith("\$default")) return null

        val receiver = when {
            Modifier.isStatic(method.modifiers) -> null
            host.receiver != null -> host.receiver
            else -> return null
        }

        val parameters = method.logicalParameterTypes()
        val arguments = buildArguments(parameters, process, subject, onFailure) ?: return null

        return runCatching {
            method.isAccessible = true
            if (method.isSuspendFunction()) {
                invokeSuspendMethod(method, receiver, arguments)
            } else {
                method.invoke(receiver, *arguments)
            }
        }.getOrElse {
            onFailure(unwrapFailure(it))
            null
        }
    }

    private fun buildArguments(
        parameterTypes: Array<Class<*>>,
        process: Process?,
        subject: Any?,
        onFailure: (Throwable) -> Unit,
    ): Array<Any?>? {
        val available = mutableListOf<Any?>()
        if (subject != null) available += subject
        if (process != null) {
            available += process
            available += process.inputStream
            available += process.outputStream
            available += process.errorStream
        }

        val arguments = arrayOfNulls<Any?>(parameterTypes.size)
        for ((index, parameterType) in parameterTypes.withIndex()) {
            val availableIndex = available.indexOfFirst { value -> value != null && isAssignable(parameterType, value.javaClass) }
            if (availableIndex >= 0) {
                arguments[index] = available.removeAt(availableIndex)
                continue
            }

            val specialValue = specialValue(parameterType, onFailure)
            if (specialValue !== NoValue) {
                arguments[index] = specialValue
                continue
            }

            return null
        }

        return arguments
    }

    private fun specialValue(parameterType: Class<*>, onFailure: (Throwable) -> Unit): Any? {
        return when {
            parameterType.name == "ai.koog.agents.mcp.metadata.McpServerInfo" ->
                createServerInfo(parameterType, onFailure) ?: NoValue

            parameterType == String::class.java -> LOCAL_SERVER_URL
            parameterType == URI::class.java -> URI.create(LOCAL_SERVER_URL)
            parameterType == URL::class.java -> URI.create("http://localhost").toURL()
            parameterType == Charset::class.java -> Charsets.UTF_8
            parameterType == Duration::class.java -> Duration.ZERO
            parameterType == Boolean::class.javaPrimitiveType || parameterType == java.lang.Boolean::class.java -> false
            parameterType == Int::class.javaPrimitiveType || parameterType == java.lang.Integer::class.java -> 0
            parameterType == Long::class.javaPrimitiveType || parameterType == java.lang.Long::class.java -> 0L
            parameterType == Double::class.javaPrimitiveType || parameterType == java.lang.Double::class.java -> 0.0
            parameterType == Float::class.javaPrimitiveType || parameterType == java.lang.Float::class.java -> 0f
            parameterType == Short::class.javaPrimitiveType || parameterType == java.lang.Short::class.java -> 0.toShort()
            parameterType == Byte::class.javaPrimitiveType || parameterType == java.lang.Byte::class.java -> 0.toByte()
            parameterType == Char::class.javaPrimitiveType || parameterType == java.lang.Character::class.java -> '\u0000'
            Map::class.java.isAssignableFrom(parameterType) -> emptyMap<Any, Any>()
            Set::class.java.isAssignableFrom(parameterType) -> emptySet<Any>()
            Collection::class.java.isAssignableFrom(parameterType) -> emptyList<Any>()
            parameterType.name == "kotlin.coroutines.CoroutineContext" -> EmptyCoroutineContext
            parameterType.name == "kotlinx.coroutines.CoroutineScope" -> object : CoroutineScope {
                override val coroutineContext = EmptyCoroutineContext
            }
            Executor::class.java.isAssignableFrom(parameterType) -> Executor { command -> command.run() }
            parameterType.isEnum -> parameterType.enumConstants?.firstOrNull() ?: NoValue
            else -> NoValue
        }
    }

    private fun createServerInfo(serverInfoClass: Class<*>, onFailure: (Throwable) -> Unit): Any? {
        val constructors = serverInfoClass.declaredConstructors
            .filterNot { it.isSynthetic || it.hasDefaultMarker() }
            .sortedBy { it.parameterCount }

        for (constructor in constructors) {
            val arguments = buildServerInfoArguments(constructor.parameterTypes) ?: continue
            val result = runCatching {
                constructor.isAccessible = true
                constructor.newInstance(*arguments)
            }.getOrElse {
                onFailure(unwrapFailure(it))
                null
            }

            if (result != null) return result
        }

        return null
    }

    private fun buildServerInfoArguments(parameterTypes: Array<Class<*>>): Array<Any?>? {
        var stringIndex = 0
        val arguments = arrayOfNulls<Any?>(parameterTypes.size)

        for ((index, parameterType) in parameterTypes.withIndex()) {
            arguments[index] = when {
                parameterType == String::class.java -> {
                    val value = when (stringIndex++) {
                        0 -> LOCAL_SERVER_URL
                        1 -> LOCAL_SERVER_NAME
                        else -> LOCAL_SERVER_VERSION
                    }
                    value
                }

                parameterType == URI::class.java -> URI.create(LOCAL_SERVER_URL)
                parameterType == URL::class.java -> URI.create("http://localhost").toURL()
                parameterType == Boolean::class.javaPrimitiveType || parameterType == java.lang.Boolean::class.java -> false
                parameterType == Int::class.javaPrimitiveType || parameterType == java.lang.Integer::class.java -> 0
                parameterType == Long::class.javaPrimitiveType || parameterType == java.lang.Long::class.java -> 0L
                parameterType == Double::class.javaPrimitiveType || parameterType == java.lang.Double::class.java -> 0.0
                parameterType == Float::class.javaPrimitiveType || parameterType == java.lang.Float::class.java -> 0f
                parameterType == Short::class.javaPrimitiveType || parameterType == java.lang.Short::class.java -> 0.toShort()
                parameterType == Byte::class.javaPrimitiveType || parameterType == java.lang.Byte::class.java -> 0.toByte()
                parameterType == Char::class.javaPrimitiveType || parameterType == java.lang.Character::class.java -> '\u0000'
                parameterType.isEnum -> parameterType.enumConstants?.firstOrNull()
                else -> null
            } ?: return null
        }

        return arguments
    }

    private suspend fun invokeSuspendMethod(
        method: Method,
        receiver: Any?,
        arguments: Array<Any?>,
    ): Any? = suspendCoroutine { continuation ->
        val invocationArguments = arguments + continuation
        try {
            val result = method.invoke(receiver, *invocationArguments)
            if (result !== COROUTINE_SUSPENDED) {
                continuation.resume(result)
            }
        } catch (t: Throwable) {
            continuation.resumeWithException(unwrapFailure(t))
        }
    }

    private fun reflectionHosts(rootClass: Class<*>): List<ReflectionHost> {
        val hosts = linkedSetOf<ReflectionHost>()
        hosts += ReflectionHost(rootClass, rootClass.objectInstanceOrNull())
        rootClass.companionInstanceOrNull()?.let { companion ->
            hosts += ReflectionHost(companion.javaClass, companion)
        }
        return hosts.toList()
    }

    private fun Class<*>.objectInstanceOrNull(): Any? =
        declaredFields
            .firstOrNull { it.name == "INSTANCE" && Modifier.isStatic(it.modifiers) }
            ?.let { field ->
                field.isAccessible = true
                field.get(null)
            }

    private fun Class<*>.companionInstanceOrNull(): Any? =
        declaredFields
            .firstOrNull { it.name == "Companion" && Modifier.isStatic(it.modifiers) }
            ?.let { field ->
                field.isAccessible = true
                field.get(null)
            }

    private fun ReflectionHost.methods(): List<Method> =
        (type.methods.asList() + type.declaredMethods.asList())
            .distinctBy { method ->
                method.name to method.parameterTypes.joinToString(separator = ",") { it.name }
            }

    private fun Method.logicalParameterTypes(): Array<Class<*>> =
        if (isSuspendFunction()) parameterTypes.copyOf(parameterTypes.size - 1) else parameterTypes

    private fun Method.logicalParameterCount(): Int = logicalParameterTypes().size

    private fun Method.isSuspendFunction(): Boolean =
        parameterTypes.lastOrNull() == Continuation::class.java

    private fun Method.matchesAnyName(names: List<String>): Boolean =
        name in names || names.any { candidate -> name.equals(candidate, ignoreCase = true) }

    private fun Method.hasAnyParameter(vararg types: Class<*>): Boolean =
        logicalParameterTypes().any { parameterType ->
            types.any { candidate ->
                candidate.isAssignableFrom(parameterType) || parameterType.isAssignableFrom(candidate)
            }
        }

    private fun Constructor<*>.hasDefaultMarker(): Boolean =
        parameterTypes.lastOrNull()?.name == "kotlin.jvm.internal.DefaultConstructorMarker"

    private fun List<String>.indexOrLast(value: String): Int =
        indexOf(value).takeIf { it >= 0 } ?: Int.MAX_VALUE

    private fun isAssignable(expected: Class<*>, actual: Class<*>): Boolean {
        val wrappedExpected = expected.wrapPrimitive()
        val wrappedActual = actual.wrapPrimitive()
        return wrappedExpected.isAssignableFrom(wrappedActual)
    }

    private fun Class<*>.wrapPrimitive(): Class<*> = when (this) {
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

    private fun unwrapFailure(throwable: Throwable): Throwable =
        when (throwable) {
            is InvocationTargetException -> throwable.targetException ?: throwable
            else -> throwable
        }

    private object NoValue
}
