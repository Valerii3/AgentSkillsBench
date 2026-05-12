package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val toolRegistry = McpToolRegistryFactory.create(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You are a helpful assistant. Use the available MCP tools when they are relevant.",
        maxIterations = 20,
        installFeatures = installExtraFeatures,
    )
}

private object McpToolRegistryFactory {
    private const val PROVIDER_CLASS_NAME = "ai.koog.agents.mcp.McpToolRegistryProvider"
    private const val SERVER_INFO_CLASS_NAME = "ai.koog.agents.mcp.metadata.McpServerInfo"

    suspend fun create(process: Process): ToolRegistry {
        val attempts = mutableListOf<String>()

        tryDirectProvider(process, attempts)?.let { return it }

        val transport = createTransport(process, attempts)
        tryProviderWithNamedMethod("fromTransport", transport, process, attempts)?.let { return it }

        val client = createClient(transport, process, attempts)
        tryProviderWithNamedMethod("fromClient", client, process, attempts)?.let { return it }

        error(
            buildString {
                append("Unable to create an MCP-backed ToolRegistry from the provided stdio process.")
                if (attempts.isNotEmpty()) {
                    append(" Attempts: ")
                    append(attempts.joinToString(" | "))
                }
            },
        )
    }

    private suspend fun tryDirectProvider(process: Process, attempts: MutableList<String>): ToolRegistry? {
        val providerClass = loadClass(PROVIDER_CLASS_NAME, attempts) ?: return null
        val invokers = providerInvokers(providerClass)

        val directMethods = invokers
            .flatMap { invoker -> invoker.methods.map { method -> invoker to method } }
            .filter { (_, method) ->
                ToolRegistry::class.java.isAssignableFrom(method.returnType) &&
                    (
                        method.name.contains("stdio", ignoreCase = true) ||
                            method.parameterTypes.any { parameterType ->
                                parameterType.isAssignableFrom(Process::class.java) ||
                                    Process::class.java.isAssignableFrom(parameterType)
                            }
                        )
            }

        for ((invoker, method) in directMethods) {
            val args = buildArguments(
                parameterTypes = invocableParameterTypes(method),
                process = process,
                transport = null,
                client = null,
                attempts = attempts,
            ) ?: continue

            invoke(invoker.receiver, method, args, attempts)?.let { result ->
                if (result is ToolRegistry) {
                    return result
                }
            }
        }

        return null
    }

    private suspend fun tryProviderWithNamedMethod(
        methodName: String,
        primaryArg: Any,
        process: Process,
        attempts: MutableList<String>,
    ): ToolRegistry? {
        val providerClass = loadClass(PROVIDER_CLASS_NAME, attempts) ?: return null

        val candidateMethods = providerInvokers(providerClass)
            .flatMap { invoker -> invoker.methods.map { method -> invoker to method } }
            .filter { (_, method) ->
                method.name == methodName && ToolRegistry::class.java.isAssignableFrom(method.returnType)
            }

        for ((invoker, method) in candidateMethods) {
            val args = buildArguments(
                parameterTypes = invocableParameterTypes(method),
                process = process,
                transport = primaryArg.takeIf { methodName == "fromTransport" },
                client = primaryArg.takeIf { methodName == "fromClient" },
                attempts = attempts,
            ) ?: continue

            invoke(invoker.receiver, method, args, attempts)?.let { result ->
                if (result is ToolRegistry) {
                    return result
                }
            }
        }

        return null
    }

    private suspend fun createTransport(process: Process, attempts: MutableList<String>): Any {
        val providerClass = loadClass(PROVIDER_CLASS_NAME, attempts)
        if (providerClass != null) {
            val providerMethods = providerInvokers(providerClass)
                .flatMap { invoker -> invoker.methods.map { method -> invoker to method } }
                .filter { (_, method) ->
                    method.name.contains("stdio", ignoreCase = true) &&
                        method.name.contains("transport", ignoreCase = true) &&
                        !ToolRegistry::class.java.isAssignableFrom(method.returnType)
                }

            for ((invoker, method) in providerMethods) {
                val args = buildArguments(
                    parameterTypes = invocableParameterTypes(method),
                    process = process,
                    transport = null,
                    client = null,
                    attempts = attempts,
                ) ?: continue

                invoke(invoker.receiver, method, args, attempts)
                    ?.takeIf { isTransportLike(it) }
                    ?.let { return it }
            }
        }

        for (className in STDIO_TRANSPORT_CLASS_NAMES) {
            val transportClass = loadClass(className, attempts) ?: continue

            instantiate(transportClass, process, transport = null, client = null, attempts = attempts)?.let { return it }

            for (factoryMethod in transportFactories(transportClass)) {
                val args = buildArguments(
                    parameterTypes = invocableParameterTypes(factoryMethod),
                    process = process,
                    transport = null,
                    client = null,
                    attempts = attempts,
                ) ?: continue

                invoke(factoryReceiver(transportClass, factoryMethod), factoryMethod, args, attempts)
                    ?.takeIf { isTransportLike(it) }
                    ?.let { return it }
            }
        }

        error("Unable to create an MCP stdio transport from the provided process.")
    }

    private suspend fun createClient(transport: Any, process: Process, attempts: MutableList<String>): Any {
        for (className in MCP_CLIENT_CLASS_NAMES) {
            val clientClass = loadClass(className, attempts) ?: continue

            instantiate(clientClass, process, transport, client = null, attempts = attempts)?.let { return it }

            for (factoryMethod in clientFactories(clientClass)) {
                val args = buildArguments(
                    parameterTypes = invocableParameterTypes(factoryMethod),
                    process = process,
                    transport = transport,
                    client = null,
                    attempts = attempts,
                ) ?: continue

                invoke(factoryReceiver(clientClass, factoryMethod), factoryMethod, args, attempts)
                    ?.takeIf { clientClass.isInstance(it) || isClientLike(it) }
                    ?.let { return it }
            }
        }

        error("Unable to create an MCP client from the stdio transport.")
    }

    private fun instantiate(
        targetClass: Class<*>,
        process: Process,
        transport: Any?,
        client: Any?,
        attempts: MutableList<String>,
    ): Any? {
        for (constructor in targetClass.declaredConstructors.sortedBy { it.parameterCount }) {
            val args = buildArguments(
                parameterTypes = constructor.parameterTypes,
                process = process,
                transport = transport,
                client = client,
                attempts = attempts,
            ) ?: continue

            try {
                constructor.isAccessible = true
                return constructor.newInstance(*args)
            } catch (failure: Throwable) {
                attempts += "ctor ${targetClass.name}${constructor.parameterTypes.contentToString()} failed: ${failure.message}"
            }
        }

        return null
    }

    private fun buildArguments(
        parameterTypes: Array<Class<*>>,
        process: Process,
        transport: Any?,
        client: Any?,
        attempts: MutableList<String>,
    ): Array<Any?>? {
        val stringUsage = mutableMapOf<String, Int>()
        val arguments = arrayOfNulls<Any?>(parameterTypes.size)

        for ((index, parameterType) in parameterTypes.withIndex()) {
            val argument = when {
                parameterType.isAssignableFrom(Process::class.java) -> process
                parameterType.isAssignableFrom(InputStream::class.java) -> process.inputStream
                parameterType.isAssignableFrom(OutputStream::class.java) -> process.outputStream
                transport != null && parameterType.isInstance(transport) -> transport
                client != null && parameterType.isInstance(client) -> client
                parameterType.name == SERVER_INFO_CLASS_NAME -> createServerInfo(attempts)
                parameterType == String::class.java -> guessStringArgument(index, stringUsage)
                parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
                parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> 0
                parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 0L
                parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> 0.0
                parameterType == java.lang.Float.TYPE || parameterType == java.lang.Float::class.java -> 0f
                !parameterType.isPrimitive -> null
                else -> return null
            }

            if (argument == null && parameterType.isPrimitive) {
                return null
            }

            arguments[index] = argument
        }

        return arguments
    }

    private fun guessStringArgument(index: Int, stringUsage: MutableMap<String, Int>): String {
        val urlCount = stringUsage.getOrDefault("url", 0)
        return when {
            index == 0 && urlCount == 0 -> {
                stringUsage["url"] = urlCount + 1
                "stdio://local-process"
            }
            else -> "local-process"
        }
    }

    private fun createServerInfo(attempts: MutableList<String>): Any? {
        val serverInfoClass = loadClass(SERVER_INFO_CLASS_NAME, attempts) ?: return null

        for (constructor in serverInfoClass.declaredConstructors.sortedBy { it.parameterCount }) {
            val args = heuristicArguments(constructor, attempts) ?: continue
            try {
                constructor.isAccessible = true
                return constructor.newInstance(*args)
            } catch (failure: Throwable) {
                attempts += "serverInfo ${constructor.parameterTypes.contentToString()} failed: ${failure.message}"
            }
        }

        return null
    }

    private fun heuristicArguments(constructor: Constructor<*>, attempts: MutableList<String>): Array<Any?>? {
        val arguments = arrayOfNulls<Any?>(constructor.parameterCount)

        constructor.parameterTypes.forEachIndexed { index, parameterType ->
            arguments[index] = when {
                parameterType == String::class.java && index == 0 -> "stdio://local-process"
                parameterType == String::class.java -> "local-process"
                parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
                parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> 0
                parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 0L
                parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> 0.0
                parameterType == java.lang.Float.TYPE || parameterType == java.lang.Float::class.java -> 0f
                parameterType.isEnum -> parameterType.enumConstants?.firstOrNull()
                !parameterType.isPrimitive -> null
                else -> {
                    attempts += "unsupported server info primitive ${parameterType.name}"
                    return null
                }
            }
        }

        return arguments
    }

    private suspend fun invoke(receiver: Any?, method: Method, args: Array<Any?>, attempts: MutableList<String>): Any? =
        suspendCoroutineUninterceptedOrReturn { continuation: Continuation<Any?> ->
            try {
                method.isAccessible = true

                val actualArgs =
                    if (isSuspendMethod(method)) {
                        args + continuation
                    } else {
                        args
                    }

                val result = method.invoke(receiver, *actualArgs)
                if (result === COROUTINE_SUSPENDED) {
                    COROUTINE_SUSPENDED
                } else {
                    result
                }
            } catch (failure: Throwable) {
                attempts += "method ${method.declaringClass.name}.${method.name}${method.parameterTypes.contentToString()} failed: ${failure.message}"
                null
            }
        }

    private fun loadClass(name: String, attempts: MutableList<String>): Class<*>? {
        return try {
            Class.forName(name)
        } catch (_: ClassNotFoundException) {
            attempts += "missing class $name"
            null
        }
    }

    private fun providerInvokers(providerClass: Class<*>): List<Invoker> {
        val invokers = mutableListOf<Invoker>()
        val singletonReceiver = singletonReceiver(providerClass)
        invokers += Invoker(singletonReceiver, providerClass.methods.toList())

        runCatching { providerClass.getDeclaredField("Companion") }
            .mapCatching { field -> field.get(null) }
            .getOrNull()
            ?.let { companion ->
                invokers += Invoker(companion, companion.javaClass.methods.toList())
            }

        return invokers
    }

    private fun singletonReceiver(type: Class<*>): Any? =
        runCatching { type.getField("INSTANCE").get(null) }.getOrNull()

    private fun invocableParameterTypes(method: Method): Array<Class<*>> =
        if (isSuspendMethod(method)) {
            method.parameterTypes.copyOf(method.parameterTypes.size - 1)
        } else {
            method.parameterTypes
        }

    private fun isSuspendMethod(method: Method): Boolean =
        method.parameterTypes.lastOrNull() == Continuation::class.java

    private fun transportFactories(transportClass: Class<*>): List<Method> =
        factoryMethods(transportClass).filter { method ->
            method.name.contains("stdio", ignoreCase = true) ||
                method.name == "create" ||
                method.name == "of" ||
                method.name == "from" ||
                method.name == "fromProcess"
        }

    private fun clientFactories(clientClass: Class<*>): List<Method> =
        factoryMethods(clientClass).filter { method ->
            method.name == "create" ||
                method.name == "of" ||
                method.name.startsWith("from") ||
                method.name.contains("transport", ignoreCase = true) ||
                method.name.contains("client", ignoreCase = true) ||
                method.name.contains("connect", ignoreCase = true)
        }

    private fun factoryMethods(type: Class<*>): List<Method> =
        type.methods.filter { method ->
            Modifier.isStatic(method.modifiers) ||
                singletonReceiver(type) != null ||
                method.declaringClass.simpleName == "Companion"
        }

    private fun factoryReceiver(type: Class<*>, method: Method): Any? {
        if (Modifier.isStatic(method.modifiers)) {
            return null
        }

        singletonReceiver(type)?.let { return it }

        return if (method.declaringClass.simpleName == "Companion") {
            runCatching { type.getDeclaredField("Companion").get(null) }.getOrNull()
        } else {
            null
        }
    }

    private fun isTransportLike(value: Any): Boolean =
        value.javaClass.name.contains("transport", ignoreCase = true)

    private fun isClientLike(value: Any): Boolean =
        value.javaClass.name.contains("client", ignoreCase = true)

    private data class Invoker(val receiver: Any?, val methods: List<Method>)

    private val STDIO_TRANSPORT_CLASS_NAMES = listOf(
        "ai.koog.agents.mcp.transport.StdioMcpTransport",
        "ai.koog.agents.mcp.transport.ProcessStdioMcpTransport",
        "ai.koog.agents.mcp.transport.ProcessMcpTransport",
        "ai.koog.agents.mcp.transport.StdioTransport",
        "ai.koog.agents.mcp.transport.McpStdioTransport",
        "ai.koog.agents.mcp.StdioMcpTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport",
        "io.modelcontextprotocol.kotlin.sdk.client.transport.StdioClientTransport",
    )

    private val MCP_CLIENT_CLASS_NAMES = listOf(
        "ai.koog.agents.mcp.client.McpClient",
        "ai.koog.agents.mcp.McpClient",
        "io.modelcontextprotocol.kotlin.sdk.client.McpClient",
    )
}
