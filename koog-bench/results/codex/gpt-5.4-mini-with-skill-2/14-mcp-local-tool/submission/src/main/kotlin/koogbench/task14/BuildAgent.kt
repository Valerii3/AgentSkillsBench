package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.Modifier

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = buildMcpToolRegistry(stdioMcpProcess)
    val llmModel = resolveLlmModel(executor)

    return AIAgent(
        promptExecutor = executor,
        llmModel = llmModel,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = {
            installExtraFeatures()
        },
    )
}

private fun buildMcpToolRegistry(process: Process): ToolRegistry {
    val providerClass = McpToolRegistryProvider::class.java
    val serverInfo = createServerInfo()

    invokeSingleArgFactory(providerClass, "fromProcess", process)?.let { return it }
    invokeSingleArgFactory(providerClass, "fromStdioProcess", process)?.let { return it }

    val transport = createTransport(providerClass, process)
    if (transport != null) {
        invokeFactoryWithTransport(providerClass, transport, serverInfo)?.let { return it }
    }

    invokeFactoryWithProcessAndServerInfo(providerClass, process, serverInfo)?.let { return it }

    error("Unable to create MCP tool registry from the provided process")
}

private fun createTransport(providerClass: Class<*>, process: Process): Any? {
    val factoryNames = listOf(
        "defaultStdioTransport",
        "stdioTransport",
        "processTransport",
        "defaultTransport",
        "fromTransport",
    )

    for (name in factoryNames) {
        invokeSingleArgFactory(providerClass, name, process)?.let { return it }
    }

    for (nested in providerClass.declaredClasses) {
        val simpleName = nested.simpleName.lowercase()
        if (!simpleName.contains("transport") && !simpleName.contains("stdio")) continue

        nested.declaredConstructors
            .firstOrNull { constructor ->
                constructor.parameterTypes.size == 1 &&
                    constructor.parameterTypes[0].isAssignableFrom(Process::class.java)
            }
            ?.let { constructor ->
                constructor.isAccessible = true
                return constructor.newInstance(process)
            }

        nested.declaredConstructors
            .firstOrNull { constructor ->
                constructor.parameterTypes.any { it.isAssignableFrom(Process::class.java) }
            }
            ?.let { constructor ->
                constructor.isAccessible = true
                val args = constructor.parameterTypes.map { parameterType ->
                    when {
                        parameterType.isAssignableFrom(Process::class.java) -> process
                        parameterType.isAssignableFrom(process.inputStream.javaClass) -> process.inputStream
                        parameterType.isAssignableFrom(process.outputStream.javaClass) -> process.outputStream
                        parameterType.isAssignableFrom(process.errorStream.javaClass) -> process.errorStream
                        else -> null
                    }
                }.toTypedArray()
                if (args.all { it != null }) {
                    return constructor.newInstance(*args.requireNoNulls())
                }
            }
    }

    return null
}

private fun invokeFactoryWithTransport(
    providerClass: Class<*>,
    transport: Any,
    serverInfo: Any,
): ToolRegistry? {
    for (method in providerClass.methods + providerClass.declaredMethods) {
        if (method.name != "fromTransport") continue
        val params = method.parameterTypes
        method.isAccessible = true
        val target = methodTarget(providerClass, method)
        when (params.size) {
            1 -> {
                if (params[0].isInstance(transport)) {
                    return method.invoke(target, transport) as? ToolRegistry
                }
            }
            2 -> {
                if (params[0].isInstance(transport) && params[1].isInstance(serverInfo)) {
                    return method.invoke(target, transport, serverInfo) as? ToolRegistry
                }
            }
        }
    }
    return null
}

private fun invokeFactoryWithProcessAndServerInfo(
    providerClass: Class<*>,
    process: Process,
    serverInfo: Any,
): ToolRegistry? {
    for (method in providerClass.methods + providerClass.declaredMethods) {
        if (method.name != "fromTransport" && method.name != "fromProcess") continue
        val params = method.parameterTypes
        method.isAccessible = true
        val target = methodTarget(providerClass, method)
        when (params.size) {
            1 -> if (params[0].isInstance(process)) return method.invoke(target, process) as? ToolRegistry
            2 -> if (params[0].isInstance(process) && params[1].isInstance(serverInfo)) {
                return method.invoke(target, process, serverInfo) as? ToolRegistry
            }
        }
    }
    return null
}

private fun invokeSingleArgFactory(
    providerClass: Class<*>,
    name: String,
    arg: Any,
): ToolRegistry? {
    for (method in providerClass.methods + providerClass.declaredMethods) {
        if (method.name != name || method.parameterTypes.size != 1) continue
        if (!method.parameterTypes[0].isInstance(arg)) continue
        method.isAccessible = true
        val result = method.invoke(methodTarget(providerClass, method), arg)
        if (result is ToolRegistry) return result
    }
    return null
}

private fun createServerInfo(): Any {
    val serverInfoClass = Class.forName("ai.koog.agents.mcp.metadata.McpServerInfo")

    for (constructor in serverInfoClass.declaredConstructors) {
        constructor.isAccessible = true
        val parameterTypes = constructor.parameterTypes
        if (parameterTypes.size == 1 && parameterTypes[0] == String::class.java) {
            return constructor.newInstance("stdio://local-mcp")
        }
        if (parameterTypes.isEmpty()) {
            return constructor.newInstance()
        }
    }

    error("Unable to create McpServerInfo instance")
}

private fun methodTarget(providerClass: Class<*>, method: java.lang.reflect.Method): Any? {
    if (Modifier.isStatic(method.modifiers)) {
        return null
    }

    providerClass.declaredFields.firstOrNull { field ->
        Modifier.isStatic(field.modifiers) && field.name == "INSTANCE"
    }?.let { field ->
        field.isAccessible = true
        return field.get(null)
    }

    providerClass.declaredFields.firstOrNull { field ->
        Modifier.isStatic(field.modifiers) && field.name == "Companion"
    }?.let { field ->
        field.isAccessible = true
        return field.get(null)
    }

    return null
}

private fun resolveLlmModel(executor: PromptExecutor): LLModel {
    val candidates = listOf(
        "llmModel",
        "model",
        "getLlmModel",
        "getModel",
    )

    for (name in candidates) {
        val method = executor.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
        if (method != null) {
            val value = runCatching { method.invoke(executor) }.getOrNull()
            if (value is LLModel) return value
        }
    }

    return OpenAIModels.Chat.GPT4oMini
}
