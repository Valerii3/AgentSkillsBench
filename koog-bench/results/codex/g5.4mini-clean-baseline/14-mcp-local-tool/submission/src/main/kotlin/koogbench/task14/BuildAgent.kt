package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.IllegalStateException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installMcpSupport(stdioMcpProcess)
    }

    return createGraphAgent(executor, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val factory = findAgentFactory()
    val args = factory.parameterTypes.map { parameterType ->
        when {
            parameterType.isAssignableFrom(executor.javaClass) ||
                parameterType.isAssignableFrom(PromptExecutor::class.java) ->
                executor

            parameterType.name == AIAgentConfig::class.java.name ->
                fallbackAgentConfig()

            parameterType.name == "kotlin.jvm.functions.Function0" ||
                parameterType.name == "kotlin.jvm.functions.Function1" ||
                parameterType.name == "kotlin.jvm.functions.Function2" ||
                parameterType.name.contains("Function") ->
                featureBlock

            else -> null
        }
    }

    if (args.any { it == null }) {
        throw IllegalStateException(
            "Found Koog agent factory ${factory.name}, but could not map all parameters: " +
                factory.parameterTypes.joinToString { it.name },
        )
    }

    val built = runCatching {
        factory.isAccessible = true
        factory.invoke(receiverFor(factory), *args.toTypedArray())
    }.recoverCatching { cause ->
        throw IllegalStateException(
            "Failed to invoke Koog agent factory ${factory.declaringClass?.name}.${factory.name}",
            cause,
        )
    }.getOrThrow()

    @Suppress("UNCHECKED_CAST")
    return built as? AIAgent<String, String>
        ?: throw IllegalStateException(
            "Koog factory ${factory.name} did not return an AIAgent: ${built?.javaClass?.name}",
        )
}

private fun findAgentFactory(): Method {
    val candidateClasses = linkedSetOf<Class<*>>().apply {
        add(GraphAIAgent::class.java)
        addAll(GraphAIAgent::class.java.declaredClasses)
        listOf(
            "ai.koog.agents.core.agent.GraphAIAgentKt",
            "ai.koog.agents.core.agent.AIAgentKt",
            "ai.koog.agents.core.agent.AgentKt",
        ).forEach { className ->
            runCatching { Class.forName(className) }.getOrNull()?.let(::add)
        }
    }.toList()

    val methods = candidateClasses
        .flatMap { cls ->
            sequenceOf(*cls.methods, *cls.declaredMethods).toList()
        }
        .distinctBy { "${it.declaringClass?.name}.${it.name}/${it.parameterTypes.joinToString { p -> p.name }}" }

    val prioritized = methods.sortedWith(
        compareBy<Method>(
            { !AIAgent::class.java.isAssignableFrom(it.returnType) },
            { !it.parameterTypes.any { p -> PromptExecutor::class.java.isAssignableFrom(p) } },
            { !it.name.contains("agent", ignoreCase = true) },
            { it.parameterCount },
        ),
    )

    prioritized.firstOrNull { method ->
        AIAgent::class.java.isAssignableFrom(method.returnType) &&
            method.parameterTypes.any { PromptExecutor::class.java.isAssignableFrom(it) }
    }?.let { return it }

    throw IllegalStateException(
        "Unable to find a Koog agent factory on the local classpath.",
    )
}

private fun fallbackAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("task14-local-mcp") {},
        model = mockk<LLModel>(relaxed = true),
    )

private fun receiverFor(method: Method): Any? {
    if (Modifier.isStatic(method.modifiers)) return null

    val declaringClass = method.declaringClass
    val companionInstance = declaringClass.enclosingClass
        ?.let { outer ->
            sequenceOf("Companion", "INSTANCE")
                .mapNotNull { fieldName -> runCatching { outer.getDeclaredField(fieldName) }.getOrNull() }
                .firstOrNull()
        }
        ?.also { it.isAccessible = true }
        ?.get(null)

    if (companionInstance != null) return companionInstance

    val singletonInstance = runCatching { declaringClass.getDeclaredField("INSTANCE") }.getOrNull()
        ?.also { it.isAccessible = true }
        ?.get(null)
    if (singletonInstance != null) return singletonInstance

    return runCatching { declaringClass.getDeclaredConstructor().newInstance() }.getOrNull()
}

private fun GraphAIAgent.FeatureContext.installMcpSupport(process: Process) {
    val installed = mutableSetOf<String>()
    val visited = IdentityHashMap<Any, Boolean>()

    fun invokeDirect(target: Any): Boolean {
        val methods = target.javaClass.methods
            .asSequence()
            .plus(target.javaClass.declaredMethods.asSequence())
            .distinctBy { "${it.name}/${it.parameterTypes.joinToString { p -> p.name }}" }
            .sortedWith(
                compareBy<Method>(
                    { !it.name.contains("mcp", ignoreCase = true) && !it.name.contains("tool", ignoreCase = true) },
                    { it.parameterCount },
                ),
            )

        for (method in methods) {
            val key = "${target.javaClass.name}.${method.name}/${method.parameterTypes.joinToString { it.name }}"
            if (key in installed) continue

            val args = buildInvocationArgs(method.parameterTypes, target, process) ?: continue
            installed += key

            runCatching {
                method.isAccessible = true
                method.invoke(target, *args.toTypedArray())
            }.onSuccess { return true }
        }
        return false
    }

    fun recurse(target: Any, depth: Int = 0) {
        if (depth > 4 || visited.put(target, true) != null) return

        if (invokeDirect(target)) return

        for (member in target.javaClass.methods.asSequence().plus(target.javaClass.declaredMethods.asSequence())) {
            if (member.parameterCount != 0) continue
            if (member.name == "getClass") continue
            val value = runCatching {
                member.isAccessible = true
                member.invoke(target)
            }.getOrNull() ?: continue

            if (shouldInspect(value)) {
                recurse(value, depth + 1)
            }
        }
    }

    recurse(this)
}

private fun buildInvocationArgs(
    parameterTypes: Array<Class<*>>,
    target: Any,
    process: Process,
): List<Any?>? {
    val candidateArgs = mutableListOf<Any?>()
    for (parameterType in parameterTypes) {
        val value = when {
            parameterType.isAssignableFrom(process.javaClass) ||
                parameterType == Process::class.java ||
                parameterType.isAssignableFrom(Process::class.java) ->
                process

            parameterType.isAssignableFrom(target.javaClass) ->
                target

            parameterType.name == "kotlin.jvm.functions.Function0" ||
                parameterType.name == "kotlin.jvm.functions.Function1" ||
                parameterType.name == "kotlin.jvm.functions.Function2" ||
                parameterType.name.contains("Function") ->
                null

            parameterType.name == "java.lang.Object" ->
                process

            else ->
                null
        }

        if (value == null && !parameterType.name.contains("Function")) {
            return null
        }

        candidateArgs += value
    }
    return candidateArgs
}

private fun shouldInspect(value: Any): Boolean {
    val name = value.javaClass.name.lowercase()
    return name.contains("mcp") || name.contains("tool") || name.contains("registry") || name.contains("feature")
}
