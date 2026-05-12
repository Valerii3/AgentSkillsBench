package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.agents.mcp.McpToolRegistryProvider
import ai.koog.agents.mcp.metadata.McpServerInfo
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createMcpToolRegistry(stdioMcpProcess)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}

private fun createMcpToolRegistry(stdioMcpProcess: Process): ToolRegistry {
    val providerClass = McpToolRegistryProvider::class.java
    val providerTarget = providerClass.fields.firstOrNull { it.name == "INSTANCE" }?.get(null)

    val transport = invokeFirstMatching(providerTarget, providerClass, stdioMcpProcess)
        ?: stdioMcpProcess

    val serverInfo = McpServerInfo(url = "http://localhost")

    invokeFromTransport(providerTarget, providerClass, transport, serverInfo)?.let { registry ->
        @Suppress("UNCHECKED_CAST")
        return registry as ToolRegistry
    }

    if (transport is ToolRegistry) {
        return transport
    }

    error("Unable to create MCP tool registry from the provided stdio process")
}

private fun invokeFirstMatching(
    provider: Any?,
    providerClass: Class<*>,
    stdioMcpProcess: Process,
): Any? {
    val candidates = listOf(
        "defaultStdioTransport",
        "stdioTransport",
        "fromStdioProcess",
        "fromProcess",
    )

    for (name in candidates) {
        val method = providerClass.methods.firstOrNull { candidate ->
            candidate.name == name &&
                candidate.parameterCount == 1 &&
                candidate.parameterTypes[0].isAssignableFrom(stdioMcpProcess::class.java)
        } ?: continue

        val result = try {
            method.invoke(provider, stdioMcpProcess)
        } catch (_: Throwable) {
            null
        }

        if (result != null) {
            return result
        }
    }

    return null
}

private fun invokeFromTransport(
    provider: Any?,
    providerClass: Class<*>,
    transport: Any,
    serverInfo: McpServerInfo,
): Any? {
    val method = providerClass.methods.firstOrNull { candidate ->
        candidate.name == "fromTransport" &&
            candidate.parameterCount == 2 &&
            candidate.parameterTypes[0].isAssignableFrom(transport::class.java) &&
            candidate.parameterTypes[1].isAssignableFrom(McpServerInfo::class.java)
    } ?: return null

    return try {
        method.invoke(provider, transport, serverInfo)
    } catch (_: Throwable) {
        null
    }
}
