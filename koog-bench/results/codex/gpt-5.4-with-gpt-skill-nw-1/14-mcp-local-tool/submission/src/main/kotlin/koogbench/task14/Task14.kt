package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import kotlin.reflect.KCallable
import kotlin.reflect.KClass
import kotlin.reflect.KFunction
import kotlin.reflect.KParameter
import kotlin.reflect.full.callSuspendBy
import kotlin.reflect.full.companionObject
import kotlin.reflect.full.companionObjectInstance
import kotlin.reflect.full.declaredMemberFunctions
import kotlin.reflect.full.memberFunctions

private const val SYSTEM_PROMPT =
    "Use the available tools when needed. After receiving tool results, answer the user directly."

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val mcpToolRegistry = createMcpToolRegistry(stdioMcpProcess)
    val baseConfig = benchAgentConfigWithRealModel(
        systemPrompt = SYSTEM_PROMPT,
        maxIterations = 8,
    )
    val configWithTools = attachToolRegistry(baseConfig, mcpToolRegistry)
    val strategy = createStrategyIfNeeded(configWithTools, mcpToolRegistry)

    return createAgent(
        executor = executor,
        agentConfig = configWithTools,
        toolRegistry = mcpToolRegistry,
        strategy = strategy,
        installExtraFeatures = installExtraFeatures,
    )
}

private suspend fun createMcpToolRegistry(process: Process): Any {
    val creationState = CreationState(
        values = listOf(
            process,
            process.inputStream,
            process.outputStream,
            process.errorStream,
        ),
    )

    val directRegistry = tryFactories(
        classNames = MCP_REGISTRY_CANDIDATES,
        state = creationState,
        returnPredicate = { it.className.contains("ToolRegistry") || it.className.contains("Registry") },
    )
    if (directRegistry != null) {
        initializeIfPossible(directRegistry, creationState)
        return directRegistry
    }

    val transport = tryFactories(
        classNames = MCP_TRANSPORT_CANDIDATES,
        state = creationState,
        returnPredicate = { it.className.contains("Transport") || it.className.contains("Connection") },
    )
    if (transport != null) {
        val withTransport = creationState.withValue(transport)
        val registryFromTransport = tryFactories(
            classNames = MCP_REGISTRY_CANDIDATES,
            state = withTransport,
            returnPredicate = { it.className.contains("ToolRegistry") || it.className.contains("Registry") },
        )
        if (registryFromTransport != null) {
            initializeIfPossible(transport, withTransport)
            initializeIfPossible(registryFromTransport, withTransport)
            return registryFromTransport
        }

        val client = tryFactories(
            classNames = MCP_CLIENT_CANDIDATES,
            state = withTransport,
            returnPredicate = { type ->
                type.className.contains("Client") ||
                    type.className.contains("Session") ||
                    type.className.contains("Connection")
            },
        )
        if (client != null) {
            val withClient = withTransport.withValue(client)
            initializeIfPossible(transport, withClient)
            initializeIfPossible(client, withClient)
            val registryFromClient = tryFactories(
                classNames = MCP_REGISTRY_CANDIDATES,
                state = withClient,
                returnPredicate = { it.className.contains("ToolRegistry") || it.className.contains("Registry") },
            )
            if (registryFromClient != null) {
                initializeIfPossible(registryFromClient, withClient)
                return registryFromClient
            }
        }
    }

    error(
        "Unable to locate a Koog MCP tool registry for the provided process. " +
            "Tried registry classes=$MCP_REGISTRY_CANDIDATES, transport classes=$MCP_TRANSPORT_CANDIDATES, " +
            "client classes=$MCP_CLIENT_CANDIDATES."
    )
}

private suspend fun attachToolRegistry(agentConfig: Any, toolRegistry: Any): Any {
    val copy = agentConfig::class.memberFunctions.firstOrNull { function ->
        function.name == "copy" &&
            function.parameters.any { parameter ->
                parameter.kind == KParameter.Kind.VALUE &&
                    parameter.name?.contains("tool", ignoreCase = true) == true
            }
    }
    if (copy != null) {
        val updated = invokeCallable(
            callable = copy,
            instance = agentConfig,
            state = CreationState(listOf(agentConfig, toolRegistry)),
        )
        if (updated != null) {
            return updated
        }
    }
    return agentConfig
}

private suspend fun createStrategyIfNeeded(agentConfig: Any, toolRegistry: Any): Any? {
    val strategy = tryFactories(
        classNames = STRATEGY_FACTORY_CANDIDATES,
        state = CreationState(
            values = listOf(agentConfig, toolRegistry),
        ),
        returnPredicate = { type -> type.className.contains("Strategy") },
    )
    return strategy
}

@Suppress("UNCHECKED_CAST")
private suspend fun createAgent(
    executor: PromptExecutor,
    agentConfig: Any,
    toolRegistry: Any,
    strategy: Any?,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val state = CreationState(
        values = buildList {
            add(executor)
            add(agentConfig)
            add(toolRegistry)
            add(installExtraFeatures)
            if (strategy != null) {
                add(strategy)
            }
        },
    )

    AGENT_FACTORY_CLASSES.forEach { factoryClassName ->
        val result = tryFactories(
            classNames = listOf(factoryClassName),
            state = state,
            returnPredicate = { type ->
                AIAgent::class.java.isAssignableFrom(type.java)
            },
        )
        if (result != null) {
            return result as AIAgent<String, String>
        }
    }

    error("Unable to construct an AIAgent from the available Koog factories.")
}

private suspend fun tryFactories(
    classNames: List<String>,
    state: CreationState,
    returnPredicate: (TypeView) -> Boolean,
): Any? {
    classNames.forEach { className ->
        loadClass(className)?.let { clazz ->
            tryCreateFromClass(clazz.kotlin, state, returnPredicate)?.let { return it }
        }
    }
    return null
}

private suspend fun tryCreateFromClass(
    kClass: KClass<*>,
    state: CreationState,
    returnPredicate: (TypeView) -> Boolean,
): Any? {
    kClass.objectInstance?.let { instance ->
        if (returnPredicate(TypeView(instance::class))) {
            return instance
        }
    }

    kClass.constructors.forEach { constructor ->
        invokeCallable(constructor, instance = null, state = state)?.let { value ->
            if (returnPredicate(TypeView(value::class))) {
                return value
            }
        }
    }

    kClass.declaredMemberFunctions.forEach { function ->
        if (function.parameters.firstOrNull()?.kind == KParameter.Kind.INSTANCE) {
            kClass.objectInstance?.let { owner ->
                invokeCallable(function, owner, state)?.let { value ->
                    if (value != null && returnPredicate(TypeView(value::class))) {
                        return value
                    }
                }
            }
        }
    }

    kClass.companionObject?.let { companion ->
        val companionInstance = kClass.companionObjectInstance ?: return@let
        companion.memberFunctions.forEach { function ->
            invokeCallable(function, companionInstance, state)?.let { value ->
                if (value != null && returnPredicate(TypeView(value::class))) {
                    return value
                }
            }
        }
    }

    kClass.java.declaredMethods
        .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) }
        .forEach { method ->
            method.isAccessible = true
            val matched = buildJavaArgs(method.parameterTypes.toList(), state) ?: return@forEach
            runCatching { method.invoke(null, *matched.toTypedArray()) }.getOrNull()?.let { value ->
                if (returnPredicate(TypeView(value::class))) {
                    return value
                }
            }
        }

    return null
}

private suspend fun initializeIfPossible(instance: Any, state: CreationState) {
    val candidateNames = setOf(
        "initialize",
        "init",
        "start",
        "connect",
        "discoverTools",
        "refreshTools",
        "syncTools",
    )

    instance::class.memberFunctions
        .filter { it.name in candidateNames }
        .forEach { function ->
            invokeCallable(function, instance, state.withValue(instance))
        }
}

private suspend fun invokeCallable(
    callable: KCallable<*>,
    instance: Any?,
    state: CreationState,
): Any? {
    val args = buildKotlinArgs(callable, instance, state) ?: return null
    return runCatching {
        when (callable) {
            is KFunction<*> -> callable.callSuspendBy(args)
            else -> callable.callBy(args)
        }
    }.getOrNull()
}

private fun buildKotlinArgs(
    callable: KCallable<*>,
    instance: Any?,
    state: CreationState,
): Map<KParameter, Any?>? {
    val result = linkedMapOf<KParameter, Any?>()

    callable.parameters.forEach { parameter ->
        when (parameter.kind) {
            KParameter.Kind.INSTANCE -> {
                if (instance == null) {
                    return null
                }
                result[parameter] = instance
            }

            KParameter.Kind.EXTENSION_RECEIVER -> {
                val receiver = state.match(parameter.type.classifier as? KClass<*>, parameter.name)
                if (receiver != null || parameter.type.isMarkedNullable) {
                    result[parameter] = receiver
                } else {
                    return null
                }
            }

            KParameter.Kind.VALUE -> {
                val value = state.match(parameter.type.classifier as? KClass<*>, parameter.name)
                if (value != null || parameter.type.isMarkedNullable) {
                    result[parameter] = value
                } else if (!parameter.isOptional) {
                    return null
                }
            }
        }
    }

    return result
}

private fun buildJavaArgs(parameterTypes: List<Class<*>>, state: CreationState): List<Any?>? {
    val args = mutableListOf<Any?>()
    parameterTypes.forEach { parameterType ->
        val matched = state.values.firstOrNull { value ->
            value != null && wrap(parameterType).isInstance(value)
        } ?: return null
        args += matched
    }
    return args
}

private fun wrap(type: Class<*>): Class<*> = when (type) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    else -> type
}

private fun loadClass(className: String): Class<*>? =
    runCatching { Class.forName(className) }.getOrNull()

private data class CreationState(val values: List<Any?>) {
    fun withValue(value: Any?): CreationState = CreationState(values + value)

    fun match(expectedType: KClass<*>?, parameterName: String?): Any? {
        val preferred = preferredValue(parameterName)
        if (preferred != null && isCompatible(expectedType, preferred)) {
            return preferred
        }

        return values.firstOrNull { candidate ->
            candidate != null && isCompatible(expectedType, candidate)
        }
    }

    private fun preferredValue(parameterName: String?): Any? {
        val name = parameterName.orEmpty()
        return when {
            name.contains("executor", ignoreCase = true) -> values.firstOrNull { it is PromptExecutor }
            name.contains("process", ignoreCase = true) -> values.firstOrNull { it is Process }
            name.contains("tool", ignoreCase = true) || name.contains("registry", ignoreCase = true) ->
                values.firstOrNull { it != null && it::class.java.name.contains("Registry") }
            name.contains("strategy", ignoreCase = true) ->
                values.firstOrNull { it != null && it::class.java.name.contains("Strategy") }
            name.contains("feature", ignoreCase = true) ->
                values.firstOrNull { it is Function1<*, *> }
            name.contains("input", ignoreCase = true) ->
                values.firstOrNull { it is java.io.InputStream }
            name.contains("output", ignoreCase = true) ->
                values.firstOrNull { it is java.io.OutputStream }
            else -> null
        }
    }

    private fun isCompatible(expectedType: KClass<*>?, candidate: Any): Boolean {
        if (expectedType == null) {
            return true
        }
        return wrap(expectedType.java).isInstance(candidate)
    }
}

private data class TypeView(val kotlin: KClass<*>) {
    val java: Class<*> = kotlin.java
    val className: String = java.name
}

private val MCP_REGISTRY_CANDIDATES = listOf(
    "ai.koog.agents.mcp.McpToolRegistry",
    "ai.koog.agents.mcp.tools.McpToolRegistry",
    "ai.koog.agents.ext.mcp.McpToolRegistry",
    "ai.koog.agents.ext.mcp.tools.McpToolRegistry",
    "ai.koog.mcp.McpToolRegistry",
    "ai.koog.agents.mcp.McpToolRegistryKt",
    "ai.koog.agents.ext.mcp.McpToolRegistryKt",
    "ai.koog.mcp.McpToolRegistryKt",
    "ai.koog.agents.mcp.McpToolsKt",
    "ai.koog.agents.ext.mcp.McpToolsKt",
    "ai.koog.mcp.McpToolsKt",
)

private val MCP_TRANSPORT_CANDIDATES = listOf(
    "ai.koog.agents.mcp.transport.ProcessStdioMcpTransport",
    "ai.koog.agents.mcp.transport.StdioMcpTransport",
    "ai.koog.agents.ext.mcp.transport.ProcessStdioMcpTransport",
    "ai.koog.agents.ext.mcp.transport.StdioMcpTransport",
    "ai.koog.mcp.transport.ProcessStdioMcpTransport",
    "ai.koog.mcp.transport.StdioMcpTransport",
    "io.modelcontextprotocol.kotlin.sdk.client.StdioClientTransport",
    "io.modelcontextprotocol.client.transport.StdioClientTransport",
)

private val MCP_CLIENT_CANDIDATES = listOf(
    "ai.koog.agents.mcp.McpClient",
    "ai.koog.agents.ext.mcp.McpClient",
    "ai.koog.mcp.McpClient",
    "io.modelcontextprotocol.kotlin.sdk.client.ClientMcpSession",
    "io.modelcontextprotocol.client.ClientMcpSession",
)

private val STRATEGY_FACTORY_CANDIDATES = listOf(
    "ai.koog.agents.core.agent.strategy.PredefinedAgentStrategiesKt",
    "ai.koog.agents.core.agent.strategy.AgentStrategiesKt",
    "ai.koog.agents.strategies.PredefinedAgentStrategiesKt",
    "ai.koog.agents.predefined.PredefinedAgentStrategiesKt",
)

private val AGENT_FACTORY_CLASSES = listOf(
    "ai.koog.agents.core.agent.GraphAIAgent",
    "ai.koog.agents.core.agent.AIAgent",
)
