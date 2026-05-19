@file:Suppress("UNCHECKED_CAST")

package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val AGENT_FACTORY_OWNERS = listOf(
    "ai.koog.agents.core.agent.AIAgentKt",
    "ai.koog.agents.core.agent.GraphAIAgentKt",
    "ai.koog.agents.core.agent.AgentKt",
    "ai.koog.agents.core.agent.AgentBuilderKt",
    "ai.koog.agents.core.agent.GraphAgentKt",
)

private val MCP_CLASS_NAMES = listOf(
    "ai.koog.agents.mcp.McpToolRegistry",
    "ai.koog.agents.mcp.MCPToolRegistry",
    "ai.koog.agents.tools.mcp.McpToolRegistry",
    "ai.koog.agents.features.mcp.McpToolRegistry",
    "ai.koog.agents.features.tools.mcp.McpToolRegistry",
    "ai.koog.agents.ext.mcp.McpToolRegistry",
    "ai.koog.mcp.McpToolRegistry",
    "ai.koog.mcp.tools.McpToolRegistry",
    "ai.koog.mcp.LocalMcpToolRegistry",
    "ai.koog.agents.mcp.StdioMcpTransport",
    "ai.koog.agents.mcp.McpStdioTransport",
    "ai.koog.agents.mcp.ProcessMcpTransport",
    "ai.koog.mcp.StdioTransport",
    "ai.koog.mcp.StdioMcpTransport",
    "ai.koog.mcp.ProcessMcpTransport",
    "ai.koog.agents.mcp.StdioMcpClient",
    "ai.koog.agents.mcp.McpClient",
    "ai.koog.mcp.StdioMcpClient",
    "ai.koog.mcp.McpClient",
    "ai.koog.agents.features.mcp.McpTools",
    "ai.koog.agents.features.mcp.McpFeature",
    "ai.koog.agents.features.mcp.McpToolFeature",
    "ai.koog.agents.features.mcp.McpToolRegistryFeature",
    "ai.koog.agents.features.mcp.LocalMcpToolFeature",
)

private val CREATOR_METHOD_HINTS = listOf(
    "fromProcess",
    "fromStdioProcess",
    "fromStdio",
    "fromTransport",
    "connectToProcess",
    "connect",
    "create",
    "build",
    "from",
    "stdio",
    "local",
)

private data class CandidateArg(val label: String, val value: Any)

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = buildConfig(extractModel(executor) ?: OpenAIModels.Chat.GPT4oMini)
    val mcpCandidates = buildMcpCandidates(stdioMcpProcess)
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installMcpIntoFeatureContext(this, mcpCandidates)
        installExtraFeatures()
    }

    val agent = buildAgentViaFactories(
        executor = executor,
        config = config,
        featureInstaller = featureInstaller,
        mcpCandidates = mcpCandidates,
    ) ?: error(
        buildString {
            append("Unable to construct Koog MCP agent. ")
            append("Tried ")
            append(mcpCandidates.size)
            append(" MCP candidates and available graph-agent factories.")
        },
    )

    return agent as AIAgent<String, String>
}

private fun buildConfig(model: LLModel): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("task14") {
            system("Use MCP tools when relevant. After receiving tool results, answer the user directly.")
        },
        model = model,
        maxAgentIterations = 20,
    )

private fun extractModel(executor: PromptExecutor): LLModel? {
    val getters = listOf("getModel", "getLlModel", "model", "llModel")
    for (name in getters) {
        val value = runCatching {
            when {
                name.startsWith("get") -> executor.javaClass.methods
                    .firstOrNull { it.name == name && it.parameterCount == 0 }
                    ?.invoke(executor)

                else -> executor.javaClass.methods
                    .firstOrNull { it.name == name && it.parameterCount == 0 }
                    ?.invoke(executor)
            }
        }.getOrNull()
        if (value is LLModel) return value
    }

    for (fieldName in listOf("model", "llModel")) {
        val value = runCatching {
            executor.javaClass.declaredFields
                .firstOrNull { it.name == fieldName }
                ?.also { it.isAccessible = true }
                ?.get(executor)
        }.getOrNull()
        if (value is LLModel) return value
    }

    return null
}

private suspend fun buildAgentViaFactories(
    executor: PromptExecutor,
    config: AIAgentConfig?,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
    mcpCandidates: List<Any>,
): Any? {
    val argSets = buildArgSets(executor, config, featureInstaller, mcpCandidates)

    val owners = buildList {
        AGENT_FACTORY_OWNERS.mapNotNullTo(this, ::loadClassOrNull)
        add(GraphAIAgent::class.java)
        add(AIAgent::class.java)
        companionInstanceOrNull(GraphAIAgent::class.java)?.let { add(it.javaClass) }
        companionInstanceOrNull(AIAgent::class.java)?.let { add(it.javaClass) }
    }.distinctBy { it.name }

    for (ownerClass in owners) {
        val target = if (isCompanionClass(ownerClass)) companionInstanceOrNull(ownerClass.enclosingClass) else null
        for (method in ownerClass.declaredMethods.sortedBy { methodScore(it) }) {
            if (method.name.contains("\$default")) continue
            if (!AIAgent::class.java.isAssignableFrom(method.returnType)) continue
            if (!Modifier.isStatic(method.modifiers) && target == null) continue

            val receiver = if (Modifier.isStatic(method.modifiers)) null else target
            for (args in argSets) {
                val invocationArgs = buildInvocationArgs(method.parameterTypes, args) ?: continue
                val result = runCatching { invokePossiblySuspend(receiver, method, invocationArgs) }.getOrNull()
                if (result != null && AIAgent::class.java.isInstance(result)) return result
            }
        }
    }

    for (ctor in GraphAIAgent::class.java.declaredConstructors.sortedBy { it.parameterCount }) {
        for (args in argSets) {
            val invocationArgs = buildInvocationArgs(ctor.parameterTypes, args) ?: continue
            val result = runCatching { ctor.newInstance(*invocationArgs) }.getOrNull()
            if (result != null && AIAgent::class.java.isInstance(result)) return result
        }
    }

    return null
}

private fun buildArgSets(
    executor: PromptExecutor,
    config: AIAgentConfig?,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
    mcpCandidates: List<Any>,
): List<List<CandidateArg>> {
    val base = buildList {
        add(CandidateArg("executor", executor))
        add(CandidateArg("features", featureInstaller))
        if (config != null) add(CandidateArg("config", config))
    }

    val argSets = mutableListOf(base)
    for ((index, mcpCandidate) in mcpCandidates.withIndex()) {
        argSets += base + CandidateArg("mcp-$index", mcpCandidate)
    }
    return argSets
}

private suspend fun buildMcpCandidates(process: Process): List<Any> {
    val rawArgs = listOf(
        CandidateArg("process", process),
        CandidateArg("stdin", process.outputStream),
        CandidateArg("stdout", process.inputStream),
        CandidateArg("stderr", process.errorStream),
    )

    val candidates = linkedSetOf<Any>()

    for (className in MCP_CLASS_NAMES) {
        val clazz = loadClassOrNull(className) ?: continue

        tryInstantiate(clazz, rawArgs)?.let(candidates::add)

        val companion = companionInstanceOrNull(clazz)
        if (companion != null) {
            tryFactoryMethods(companion, companion.javaClass, rawArgs).forEach(candidates::add)
        }

        tryFactoryMethods(null, clazz, rawArgs).forEach(candidates::add)
    }

    candidates += process
    return candidates.toList()
}

private fun tryInstantiate(clazz: Class<*>, args: List<CandidateArg>): Any? {
    for (ctor in clazz.declaredConstructors.sortedBy { it.parameterCount }) {
        val invocationArgs = buildInvocationArgs(ctor.parameterTypes, args) ?: continue
        val instance = runCatching {
            ctor.isAccessible = true
            ctor.newInstance(*invocationArgs)
        }.getOrNull()
        if (instance != null) return instance
    }
    return null
}

private suspend fun tryFactoryMethods(target: Any?, owner: Class<*>, args: List<CandidateArg>): List<Any> {
    val results = mutableListOf<Any>()

    for (method in owner.declaredMethods.sortedBy { methodScore(it) }) {
        if (method.name.contains("\$default")) continue
        if (CREATOR_METHOD_HINTS.none { hint -> method.name.contains(hint, ignoreCase = true) }) continue
        if (!Modifier.isStatic(method.modifiers) && target == null) continue

        val invocationArgs = buildInvocationArgs(method.parameterTypes, args) ?: continue
        val value = runCatching {
            invokePossiblySuspend(
                target = if (Modifier.isStatic(method.modifiers)) null else target,
                method = method,
                args = invocationArgs,
            )
        }.getOrNull() ?: continue

        results += value
    }

    return results
}

private suspend fun installMcpIntoFeatureContext(
    featureContext: GraphAIAgent.FeatureContext,
    mcpCandidates: List<Any>,
) {
    for (candidate in mcpCandidates) {
        if (tryInstallOnFeatureContext(featureContext, candidate)) return
    }
}

private suspend fun tryInstallOnFeatureContext(featureContext: Any, candidate: Any): Boolean {
    val featureMethods = featureContext.javaClass.methods.sortedBy { methodScore(it) }
    for (method in featureMethods) {
        if (method.name.contains("\$default")) continue
        if (method.parameterTypes.isEmpty()) continue
        if (!isInstallLike(method.name)) continue

        val invocationArgs = buildInvocationArgs(
            method.parameterTypes,
            listOf(CandidateArg("candidate", candidate)),
        ) ?: continue

        val success = runCatching {
            invokePossiblySuspend(featureContext, method, invocationArgs)
            true
        }.getOrDefault(false)

        if (success) return true
    }

    val candidateMethods = candidate.javaClass.methods.sortedBy { methodScore(it) }
    for (method in candidateMethods) {
        if (method.name.contains("\$default")) continue
        if (!isInstallLike(method.name)) continue

        val invocationArgs = buildInvocationArgs(
            method.parameterTypes,
            listOf(CandidateArg("featureContext", featureContext)),
        ) ?: continue

        val success = runCatching {
            invokePossiblySuspend(candidate, method, invocationArgs)
            true
        }.getOrDefault(false)

        if (success) return true
    }

    return false
}

private fun isInstallLike(name: String): Boolean =
    listOf("install", "tool", "registry", "mcp", "client", "transport", "add", "use")
        .any { token -> name.contains(token, ignoreCase = true) }

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    availableArgs: List<CandidateArg>,
): Array<Any?>? {
    val effectiveTypes = if (parameterTypes.lastOrNull() == Continuation::class.java) {
        parameterTypes.dropLast(1)
    } else {
        parameterTypes.toList()
    }

    val used = BooleanArray(availableArgs.size)
    val resolved = arrayOfNulls<Any?>(effectiveTypes.size)

    for ((index, parameterType) in effectiveTypes.withIndex()) {
        val matchIndex = availableArgs.indices.firstOrNull { candidateIndex ->
            !used[candidateIndex] && parameterType.boxed().isAssignableFrom(availableArgs[candidateIndex].value.javaClass)
        } ?: return null

        used[matchIndex] = true
        resolved[index] = availableArgs[matchIndex].value
    }

    return resolved
}

private suspend fun invokePossiblySuspend(target: Any?, method: Method, args: Array<Any?>): Any? {
    method.isAccessible = true

    return if (method.parameterTypes.lastOrNull() == Continuation::class.java) {
        suspendCoroutineUninterceptedOrReturn { continuation ->
            val fullArgs = args + continuation
            try {
                val result = method.invoke(target, *fullArgs)
                if (result === COROUTINE_SUSPENDED) {
                    COROUTINE_SUSPENDED
                } else {
                    continuation.resume(result)
                    COROUTINE_SUSPENDED
                }
            } catch (t: Throwable) {
                continuation.resumeWithException(t.cause ?: t)
                COROUTINE_SUSPENDED
            }
        }
    } else {
        method.invoke(target, *args)
    }
}

private fun methodScore(method: Method): String =
    buildString {
        if (!isInstallLike(method.name)) append('z') else append('a')
        append(method.parameterCount.toString().padStart(2, '0'))
        append(method.name)
    }

private fun loadClassOrNull(name: String): Class<*>? =
    runCatching { Class.forName(name) }.getOrNull()

private fun companionInstanceOrNull(owner: Class<*>?): Any? {
    if (owner == null) return null

    return runCatching {
        owner.declaredFields
            .firstOrNull { it.name == "Companion" }
            ?.also { it.isAccessible = true }
            ?.get(null)
    }.getOrNull()
}

private fun isCompanionClass(clazz: Class<*>): Boolean =
    clazz.simpleName == "Companion" && clazz.enclosingClass != null

private fun Class<*>.boxed(): Class<*> = when (this) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Void.TYPE -> java.lang.Void::class.java
    else -> this
}
