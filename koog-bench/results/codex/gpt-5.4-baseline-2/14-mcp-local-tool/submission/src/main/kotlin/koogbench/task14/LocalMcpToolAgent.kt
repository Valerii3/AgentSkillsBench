package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicBoolean

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = defaultAgentConfig()
    val featureInstalled = AtomicBoolean(false)
    val featureInstaller: (Any?) -> Unit = { ctx ->
        val featureContext = ctx as? GraphAIAgent.FeatureContext
        if (featureContext != null && featureInstalled.compareAndSet(false, true)) {
            runCatching { with(featureContext) { installExtraFeatures() } }
            installMcpTools(ctx, stdioMcpProcess)
        }
    }

    return constructAgent(executor, config, featureInstaller, stdioMcpProcess)
}

private fun defaultAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("task14-mcp-local-tool") {
            system("Use available tools when needed and return the final assistant answer.")
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 20,
    )

private fun constructAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: (Any?) -> Unit,
    stdioMcpProcess: Process,
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java

    val candidates = buildList {
        addAll(graphAgentClass.declaredConstructors.map { Callable.Constructor(it) })
        addAll(graphAgentClass.constructors.map { Callable.Constructor(it) })
        addAll(graphAgentClass.methods.map { Callable.Method(graphAgentClass, it) })
        addAll(staticFactoryCandidates(graphAgentClass))
        addAll(knownSyntheticFactoryCandidates())
    }

    for (candidate in candidates) {
        val result = runCatching { candidate.tryInvoke(executor, config, featureInstaller) }.getOrNull()
        if (result != null && result is AIAgent<*, *>) {
            applyFeatureHooks(result, featureInstaller, stdioMcpProcess)
            @Suppress("UNCHECKED_CAST")
            return result as AIAgent<String, String>
        }
    }

    error("Unable to construct GraphAIAgent using the available Koog runtime API.")
}

private fun applyFeatureHooks(
    agent: Any,
    featureInstaller: (Any?) -> Unit,
    stdioMcpProcess: Process,
) {
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

    fun visit(node: Any?) {
        if (node == null || !visited.add(node)) return

        val methods = (node.javaClass.methods.asSequence() + node.javaClass.declaredMethods.asSequence())
            .distinctBy { Triple(it.name, it.parameterCount, it.returnType) }
            .filter { method ->
                val lowered = method.name.lowercase()
                lowered.contains("feature") ||
                    lowered.contains("install") ||
                    lowered.contains("tool") ||
                    lowered.contains("mcp")
            }
            .toList()

        for (method in methods) {
            runCatching {
                method.trySetAccessible()
                when {
                    method.parameterCount == 1 && isKotlinFunctionType(method.parameterTypes[0]) -> {
                        method.invoke(node, { child: Any? ->
                            featureInstaller(child)
                            if (child != null) {
                                installMcpTools(child, stdioMcpProcess)
                                visit(child)
                            }
                        })
                    }
                    method.parameterCount == 0 && method.returnType != Void.TYPE -> {
                        visit(method.invoke(node))
                    }
                }
            }
        }
    }

    visit(agent)
}

private sealed interface Callable {
    fun tryInvoke(
        executor: PromptExecutor,
        config: AIAgentConfig,
        featureInstaller: (Any?) -> Unit,
    ): Any?

    class Constructor(private val ctor: Constructor<*>) : Callable {
        override fun tryInvoke(
            executor: PromptExecutor,
            config: AIAgentConfig,
            featureInstaller: (Any?) -> Unit,
        ): Any? {
            val args = buildArguments(ctor.parameterTypes, executor, config, featureInstaller) ?: return null
            ctor.trySetAccessible()
            return ctor.newInstance(*args)
        }
    }

    class Method(
        private val owner: Class<*>,
        private val method: java.lang.reflect.Method,
    ) : Callable {
        override fun tryInvoke(
            executor: PromptExecutor,
            config: AIAgentConfig,
            featureInstaller: (Any?) -> Unit,
        ): Any? {
            if (!java.lang.reflect.Modifier.isStatic(method.modifiers)) return null
            val args = buildArguments(method.parameterTypes, executor, config, featureInstaller) ?: return null
            method.trySetAccessible()
            return method.invoke(null, *args)
        }
    }

    class InstanceMethod(
        private val owner: Any,
        private val method: java.lang.reflect.Method,
    ) : Callable {
        override fun tryInvoke(
            executor: PromptExecutor,
            config: AIAgentConfig,
            featureInstaller: (Any?) -> Unit,
        ): Any? {
            val args = buildArguments(method.parameterTypes, executor, config, featureInstaller) ?: return null
            method.trySetAccessible()
            return method.invoke(owner, *args)
        }
    }
}

private fun staticFactoryCandidates(owner: Class<*>): List<Callable> =
    owner.declaredClasses.flatMap { nested ->
        val companionInstance = companionInstance(owner, nested)
        if (companionInstance != null) {
            nested.declaredMethods.map { Callable.InstanceMethod(companionInstance, it) }
        } else {
            nested.declaredMethods.map { Callable.Method(nested, it) }
        }
    }

private fun knownSyntheticFactoryCandidates(): List<Callable> {
    val candidates = listOf(
        "ai.koog.agents.core.agent.GraphAIAgentKt",
        "ai.koog.agents.core.agent.AIAgentKt",
        "ai.koog.agents.core.agent.AgentKt",
        "ai.koog.agents.core.agent.GraphAIAgentBuilderKt",
    )

    return candidates.flatMap { className ->
        val clazz = runCatching { Class.forName(className) }.getOrNull() ?: return@flatMap emptyList()
        clazz.declaredMethods.map { Callable.Method(clazz, it) }
    }
}

private fun companionInstance(owner: Class<*>, nested: Class<*>): Any? {
    val fieldCandidates = buildList {
        add("Companion")
        if (nested.simpleName == "Companion") add("Companion")
        if (nested.simpleName == "INSTANCE") add("INSTANCE")
    }

    for (fieldName in fieldCandidates) {
        val field = runCatching { owner.getDeclaredField(fieldName) }.getOrNull() ?: continue
        field.trySetAccessible()
        val value = runCatching { field.get(null) }.getOrNull()
        if (value != null) return value
    }

    for (fieldName in listOf("INSTANCE")) {
        val field = runCatching { nested.getDeclaredField(fieldName) }.getOrNull() ?: continue
        field.trySetAccessible()
        val value = runCatching { field.get(null) }.getOrNull()
        if (value != null) return value
    }
    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, parameterType) in parameterTypes.withIndex()) {
        args[index] = when {
            parameterType.isAssignableFrom(executor.javaClass) || parameterType == PromptExecutor::class.java ->
                executor
            parameterType.isAssignableFrom(config.javaClass) || parameterType == AIAgentConfig::class.java ->
                config
            isKotlinFunctionType(parameterType) ->
                featureInstaller
            parameterType == String::class.java ->
                ""
            parameterType == Boolean::class.javaPrimitiveType || parameterType == java.lang.Boolean::class.java ->
                false
            parameterType == Int::class.javaPrimitiveType || parameterType == java.lang.Integer::class.java ->
                0
            else -> return null
        }
    }
    return args
}

private fun isKotlinFunctionType(type: Class<*>): Boolean =
    kotlin.jvm.functions.Function0::class.java.isAssignableFrom(type) ||
        kotlin.jvm.functions.Function1::class.java.isAssignableFrom(type) ||
        kotlin.jvm.functions.Function2::class.java.isAssignableFrom(type) ||
        kotlin.jvm.functions.Function3::class.java.isAssignableFrom(type) ||
        kotlin.jvm.functions.Function4::class.java.isAssignableFrom(type)

private fun installMcpTools(root: Any, stdioMcpProcess: Process) {
    val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

    fun visit(node: Any?) {
        if (node == null || !visited.add(node)) return

        val methods = (node.javaClass.methods.asSequence() + node.javaClass.declaredMethods.asSequence())
            .distinctBy { Triple(it.name, it.parameterCount, it.returnType) }
            .filter { method ->
                val lowered = method.name.lowercase()
                lowered.contains("mcp") ||
                    lowered.contains("tool") ||
                    lowered.contains("registry") ||
                    lowered.contains("feature") ||
                    lowered.contains("install")
            }
            .toList()

        for (method in methods) {
            runCatching {
                method.trySetAccessible()
                when {
                    method.parameterCount == 1 && Process::class.java.isAssignableFrom(method.parameterTypes[0]) -> {
                        method.invoke(node, stdioMcpProcess)
                    }
                    method.parameterCount == 1 && isKotlinFunctionType(method.parameterTypes[0]) -> {
                        method.invoke(node, { child: Any? -> visit(child) })
                    }
                    method.parameterCount == 0 && method.returnType != Void.TYPE -> {
                        visit(method.invoke(node))
                    }
                }
            }
        }
    }

    visit(root)
}
