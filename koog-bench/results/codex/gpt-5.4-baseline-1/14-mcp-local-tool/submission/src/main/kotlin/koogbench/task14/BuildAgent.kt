package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val TASK_PROMPT_ID = "task14-local-mcp"

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt(TASK_PROMPT_ID) {
            system("You are a concise assistant. Use available tools when they help answer the user.")
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 20,
    )

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installMcpToolsFromProcess(stdioMcpProcess)
    }

    return createGraphAgent(executor, config, featureInstaller)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val constructors = GraphAIAgent::class.java.constructors
        .filter { Modifier.isPublic(it.modifiers) }
        .sortedWith(
            compareByDescending<java.lang.reflect.Constructor<*>> { ctor ->
                val types = ctor.parameterTypes
                when {
                    types.any { isFunctionType(it) } -> 2
                    else -> 1
                }
            }.thenBy { it.parameterCount },
        )

    val constructor = constructors.firstOrNull { candidate ->
        val types = candidate.parameterTypes
        types.any { PromptExecutor::class.java.isAssignableFrom(it) } &&
            types.any { AIAgentConfig::class.java.isAssignableFrom(it) }
    } ?: error("Unable to locate a usable GraphAIAgent constructor")

    val args = constructor.parameterTypes.map { paramType ->
        when {
            PromptExecutor::class.java.isAssignableFrom(paramType) -> executor
            AIAgentConfig::class.java.isAssignableFrom(paramType) -> config
            isFunctionType(paramType) -> featureInstaller
            else -> defaultValue(paramType)
        }
    }.toTypedArray()

    @Suppress("UNCHECKED_CAST")
    return constructor.newInstance(*args) as AIAgent<String, String>
}

private fun GraphAIAgent.FeatureContext.installMcpToolsFromProcess(process: Process) {
    if (invokeMcpCandidate(this, process)) return

    val candidateClassNames = listOf(
        "ai.koog.agents.features.mcp.feature.MCP",
        "ai.koog.agents.features.mcp.feature.Mcp",
        "ai.koog.agents.features.mcp.feature.MCPFeature",
        "ai.koog.agents.features.mcp.feature.McpFeature",
        "ai.koog.agents.features.mcp.feature.McpTools",
        "ai.koog.agents.features.mcp.feature.McpToolsFeature",
        "ai.koog.agents.features.mcp.feature.McpToolsKt",
        "ai.koog.agents.features.mcp.feature.MCPKt",
        "ai.koog.agents.features.mcp.feature.McpKt",
        "ai.koog.agents.features.mcp.MCP",
        "ai.koog.agents.features.mcp.Mcp",
        "ai.koog.agents.features.mcp.McpTools",
        "ai.koog.agents.features.mcp.McpToolsKt",
        "ai.koog.agents.features.mcp.MCPKt",
        "ai.koog.agents.features.mcp.McpKt",
    )

    for (className in candidateClassNames) {
        if (invokeMcpCandidateClass(className, this, process)) return
    }

    error("Unable to locate Koog MCP installation API for the provided local process")
}

private fun invokeMcpCandidate(owner: Any, process: Process): Boolean {
    return owner.javaClass.methods
        .asSequence()
        .plus(owner.javaClass.declaredMethods.asSequence())
        .distinctBy { methodKey(it) }
        .any { method ->
            method.tryInvokeWithProcess(owner, process)
        }
}

private fun invokeMcpCandidateClass(className: String, context: Any, process: Process): Boolean {
    val clazz = runCatching { Class.forName(className) }.getOrNull() ?: return false

    val staticMethods = clazz.methods.asSequence()
        .plus(clazz.declaredMethods.asSequence())
        .filter { Modifier.isStatic(it.modifiers) }
        .distinctBy { methodKey(it) }

    if (staticMethods.any { method -> method.tryInvokeWithProcess(null, process, context) }) {
        return true
    }

    val targets = buildList<Any> {
        runCatching { clazz.getField("INSTANCE").get(null) as Any? }.getOrNull()?.let { add(it) }
        runCatching { clazz.getField("Companion").get(null) as Any? }.getOrNull()?.let { add(it) }
    }

    return targets.any { target ->
        target.javaClass.methods.asSequence().plus(target.javaClass.declaredMethods.asSequence())
            .distinctBy { methodKey(it) }
            .any { method -> method.tryInvokeWithProcess(target, process, context) }
    }
}

private fun Method.tryInvokeWithProcess(receiver: Any?, process: Process, context: Any? = null): Boolean {
    if (!Modifier.isPublic(modifiers)) {
        isAccessible = true
    }

    if (parameterCount == 1) {
        val paramType = parameterTypes[0]
        val arg = when {
            paramType.isAssignableFrom(Process::class.java) -> process
            paramType.isAssignableFrom(context?.javaClass ?: Any::class.java) && context != null -> context
            else -> null
        } ?: return false

        if (!isCompatibleReturnType()) return false

        runCatching {
            if (receiver == null) invoke(null, arg) else invoke(receiver, arg)
        }.getOrNull() ?: return false
        return true
    }

    if (parameterCount == 2 && context != null) {
        val matchesFirst = parameterTypes[0].isAssignableFrom(Process::class.java)
        val matchesSecond = parameterTypes[1].isAssignableFrom(context.javaClass)
        val matchesReverse = parameterTypes[1].isAssignableFrom(Process::class.java) && parameterTypes[0].isAssignableFrom(context.javaClass)
        if (!(matchesFirst && matchesSecond || matchesReverse)) return false

        runCatching {
            if (receiver == null) {
                if (matchesFirst) invoke(null, process, context) else invoke(null, context, process)
            } else {
                if (matchesFirst) invoke(receiver, process, context) else invoke(receiver, context, process)
            }
        }.getOrNull() ?: return false
        return true
    }

    return false
}

private fun Method.isCompatibleReturnType(): Boolean =
    returnType == Void.TYPE || returnType == java.lang.Void.TYPE || returnType == Unit::class.java

private fun methodKey(method: Method): String =
    buildString {
        append(method.name)
        append('(')
        append(method.parameterTypes.joinToString(",") { it.name })
        append(')')
    }

private fun defaultValue(type: Class<*>): Any? = when {
    !type.isPrimitive -> null
    type == java.lang.Boolean.TYPE -> false
    type == java.lang.Byte.TYPE -> 0.toByte()
    type == java.lang.Short.TYPE -> 0.toShort()
    type == java.lang.Integer.TYPE -> 0
    type == java.lang.Long.TYPE -> 0L
    type == java.lang.Float.TYPE -> 0f
    type == java.lang.Double.TYPE -> 0.0
    type == java.lang.Character.TYPE -> 0.toChar()
    else -> null
}

private fun isFunctionType(type: Class<*>): Boolean =
    Function1::class.java.isAssignableFrom(type) || type.name.startsWith("kotlin.jvm.functions.Function")
