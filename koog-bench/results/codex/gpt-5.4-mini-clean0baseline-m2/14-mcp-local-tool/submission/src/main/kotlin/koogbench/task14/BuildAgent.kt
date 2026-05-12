package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap
import kotlin.jvm.functions.Function1

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installLocalMcpTools(this, stdioMcpProcess)
        installExtraFeatures()
    }

    return createGraphAgent(executor, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java
    val rawFeatureBlock = featureBlock as Function1<Any?, Unit>
    val config = createDefaultAgentConfig()

    graphAgentClass.constructors
        .sortedWith(compareBy<Constructor<*>> { it.parameterCount }.reversed())
        .firstNotNullOfOrNull { constructor ->
            instantiateExecutable(constructor.parameterTypes, constructor, null, executor, config, rawFeatureBlock)
        }
        ?.let { return it as AIAgent<String, String> }

    graphAgentClass.methods
        .asSequence()
        .filter { Modifier.isStatic(it.modifiers) }
        .sortedWith(compareBy<Method> { it.parameterCount }.reversed())
        .firstNotNullOfOrNull { method ->
            instantiateExecutable(method.parameterTypes, method, null, executor, config, rawFeatureBlock)
        }
        ?.let { return it as AIAgent<String, String> }

    val companion = runCatching {
        graphAgentClass.getField("Companion").get(null)
    }.getOrNull()
    if (companion != null) {
        companion.javaClass.methods
            .sortedWith(compareBy<Method> { it.parameterCount }.reversed())
            .firstNotNullOfOrNull { method ->
                instantiateExecutable(method.parameterTypes, method, companion, executor, config, rawFeatureBlock)
            }
            ?.let { return it as AIAgent<String, String> }
    }

    error("Unable to construct GraphAIAgent reflectively for Koog MCP integration")
}

private fun createDefaultAgentConfig(): Any? {
    val configClass = runCatching {
        Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig")
    }.getOrNull() ?: return null

    val noArg = configClass.declaredConstructors.firstOrNull { it.parameterCount == 0 } ?: return null
    noArg.isAccessible = true
    return runCatching { noArg.newInstance() }.getOrNull()
}

private fun instantiateExecutable(
    parameterTypes: Array<Class<*>>,
    executable: Any,
    instance: Any?,
    executor: PromptExecutor,
    config: Any?,
    featureBlock: Function1<Any?, Unit>,
): Any? {
    val args = matchArguments(parameterTypes, executor, config, featureBlock) ?: return null
    return runCatching {
        when (executable) {
            is Constructor<*> -> {
                executable.isAccessible = true
                executable.newInstance(*args)
            }
            is Method -> {
                executable.isAccessible = true
                executable.invoke(instance, *args)
            }
            else -> null
        }
    }.getOrNull()
}

private fun matchArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: Any?,
    featureBlock: Function1<Any?, Unit>,
): Array<Any?>? {
    fun accepts(type: Class<*>, value: Any): Boolean =
        type.isAssignableFrom(value.javaClass) || type == Any::class.java

    fun acceptsFunction(type: Class<*>) = Function1::class.java.isAssignableFrom(type)

    return when {
        parameterTypes.size == 1 && accepts(parameterTypes[0], executor) -> arrayOf(executor)
        parameterTypes.size == 2 &&
            accepts(parameterTypes[0], executor) &&
            acceptsFunction(parameterTypes[1]) -> arrayOf(executor, featureBlock)

        parameterTypes.size == 2 &&
            config != null &&
            accepts(parameterTypes[0], config) &&
            accepts(parameterTypes[1], executor) -> arrayOf(config, executor)

        parameterTypes.size == 3 &&
            accepts(parameterTypes[0], executor) &&
            config != null &&
            accepts(parameterTypes[1], config) &&
            acceptsFunction(parameterTypes[2]) -> arrayOf(executor, config, featureBlock)

        parameterTypes.size == 3 &&
            config != null &&
            accepts(parameterTypes[0], config) &&
            accepts(parameterTypes[1], executor) &&
            acceptsFunction(parameterTypes[2]) -> arrayOf(config, executor, featureBlock)

        parameterTypes.size == 3 &&
            accepts(parameterTypes[0], executor) &&
            acceptsFunction(parameterTypes[1]) &&
            config != null &&
            accepts(parameterTypes[2], config) -> arrayOf(executor, featureBlock, config)

        else -> null
    }
}

private fun installLocalMcpTools(context: Any, process: Process) {
    val visited = IdentityHashMap<Any, Boolean>()
    walkMcpBuilders(context, process, visited, depth = 0)
}

private fun walkMcpBuilders(
    target: Any,
    process: Process,
    visited: IdentityHashMap<Any, Boolean>,
    depth: Int,
) {
    if (depth > 6 || visited.put(target, true) != null) return

    val methods = target.javaClass.methods

    val directProcessMethod = methods.firstOrNull { method ->
        looksMcpRelated(method.name) &&
            method.parameterCount == 1 &&
            isProcessType(method.parameterTypes[0])
    }
    if (directProcessMethod != null) {
        invokeMethod(target, directProcessMethod, arrayOf(process))
        return
    }

    val functionMethod = methods.firstOrNull { method ->
        looksMcpRelated(method.name) &&
            method.parameterCount == 1 &&
            Function1::class.java.isAssignableFrom(method.parameterTypes[0])
    }
    if (functionMethod != null) {
        invokeMethod(
            target,
            functionMethod,
            arrayOf(
                Function1<Any?, Unit> { nested ->
                    if (nested != null) {
                        walkMcpBuilders(nested, process, visited, depth + 1)
                    }
                },
            ),
        )
        return
    }

    val nestedBuilder = methods.firstOrNull { method ->
        looksMcpRelated(method.name) && method.parameterCount == 0
    }
    if (nestedBuilder != null) {
        val nested = invokeMethod(target, nestedBuilder, emptyArray()) ?: return
        if (nested !== target) {
            walkMcpBuilders(nested, process, visited, depth + 1)
        }
    }
}

private fun looksMcpRelated(name: String): Boolean {
    val lower = name.lowercase()
    return lower.contains("mcp") ||
        lower.contains("tool") ||
        lower.contains("registry") ||
        lower.contains("stdio") ||
        lower.contains("transport") ||
        lower.contains("server") ||
        lower.contains("client")
}

private fun isProcessType(type: Class<*>): Boolean =
    type.isAssignableFrom(Process::class.java) || Process::class.java.isAssignableFrom(type)

private fun invokeMethod(target: Any, method: Method, args: Array<Any?>): Any? = runCatching {
    method.isAccessible = true
    method.invoke(target, *args)
}.getOrNull()
