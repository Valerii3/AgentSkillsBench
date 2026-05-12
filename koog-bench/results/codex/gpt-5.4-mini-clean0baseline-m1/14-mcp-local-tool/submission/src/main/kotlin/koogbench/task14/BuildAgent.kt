package koogbench.task14

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Modifier
import java.lang.Process
import java.util.IdentityHashMap

suspend fun buildAgent(
    executor: PromptExecutor,
    stdioMcpProcess: Process,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = createAgentConfig()
    val featureBlock: (Any?) -> Unit = { context ->
        installMcpTools(context, stdioMcpProcess)

        if (context is GraphAIAgent.FeatureContext) {
            context.installExtraFeatures()
        }
    }

    val agent = instantiateAgent(executor, config, featureBlock)
    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createAgentConfig(): AIAgentConfig {
    return AIAgentConfig(
        prompt = prompt("task14-local-mcp") {
            system("Use the available MCP tools to solve the task.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )
}

private fun instantiateAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
): Any {
    val candidateTypeNames = listOf(
        "ai.koog.agents.core.agent.GraphAIAgent",
        "ai.koog.agents.core.agent.AIAgent",
    )

    for (typeName in candidateTypeNames) {
        val candidateClass = runCatching { Class.forName(typeName) }.getOrNull() ?: continue

        createViaConstructors(candidateClass, executor, config, featureBlock)?.let { return it }
        createViaCompanion(candidateClass, executor, config, featureBlock)?.let { return it }
        createViaStaticFactories(candidateClass, executor, config, featureBlock)?.let { return it }
    }

    error("Unable to instantiate a Koog agent from the available runtime classes")
}

private fun createViaConstructors(
    clazz: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
): Any? {
    val constructors = clazz.declaredConstructors
        .asSequence()
        .filterNot { ctor ->
            ctor.parameterTypes.any { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" }
        }
        .sortedBy { it.parameterCount }

    for (constructor in constructors) {
        val args = resolveArguments(constructor.parameterTypes, executor, config, featureBlock)
        if (args != null) {
            constructor.isAccessible = true
            return runCatching { constructor.newInstance(*args) }.getOrNull()
        }
    }

    return null
}

private fun createViaCompanion(
    clazz: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
): Any? {
    val companion = runCatching {
        val field = clazz.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    }.getOrNull() ?: return null

    return createViaMethods(companion, executor, config, featureBlock)
}

private fun createViaStaticFactories(
    clazz: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
): Any? {
    return createViaMethods(clazz, executor, config, featureBlock, staticOnly = true)
}

private fun createViaMethods(
    target: Any,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
    staticOnly: Boolean = false,
): Any? {
    val methods = when (target) {
        is Class<*> -> target.declaredMethods.asSequence()
        else -> target::class.java.methods.asSequence()
    }

    val filtered = methods
        .filter { method ->
            method.name in setOf("invoke", "create", "build", "of", "from") ||
                method.name.contains("agent", ignoreCase = true)
        }
        .filterNot { it.parameterTypes.any { type -> type.name == "kotlin.jvm.internal.DefaultConstructorMarker" } }
        .sortedBy { it.parameterCount }

    for (method in filtered) {
        if (staticOnly && !Modifier.isStatic(method.modifiers)) continue
        val args = resolveArguments(method.parameterTypes, executor, config, featureBlock)
        if (args != null) {
            method.isAccessible = true
            val receiver = if (Modifier.isStatic(method.modifiers) || target is Class<*>) null else target
            return runCatching {
                method.invoke(receiver, *args)
            }.getOrNull()
        }
    }

    return null
}

private fun resolveArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: Any,
): Array<Any?>? {
    val available = listOf(
        executor,
        config,
        featureBlock,
    )
    val used = BooleanArray(available.size)
    val result = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, parameterType) in parameterTypes.withIndex()) {
        val matchIndex = available.indices.firstOrNull { candidateIndex ->
            !used[candidateIndex] && matchesParameter(parameterType, available[candidateIndex])
        }
            ?: return null

        used[matchIndex] = true
        result[index] = available[matchIndex]
    }

    return result
}

private fun matchesParameter(parameterType: Class<*>, value: Any): Boolean {
    val valueClass = value.javaClass
    return when {
        parameterType.isAssignableFrom(valueClass) -> true
        parameterType.isPrimitive && primitiveWrapper(parameterType)?.isAssignableFrom(valueClass) == true -> true
        parameterType.name.startsWith("kotlin.jvm.functions.Function1") && value is kotlin.jvm.functions.Function1<*, *> -> true
        else -> false
    }
}

private fun primitiveWrapper(type: Class<*>): Class<*>? = when (type) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    else -> null
}

private fun installMcpTools(root: Any?, process: Process) {
    if (root == null) return

    val visited = IdentityHashMap<Any, Boolean>()
    fun walk(node: Any, depth: Int) {
        if (depth > 6 || visited.put(node, true) != null) return

        if (tryInvokeProcessAwareMember(node, process, depth)) {
            return
        }

        for (nested in extractNestedCandidates(node)) {
            if (nested != null && nested !== node) {
                walk(nested, depth + 1)
            }
        }
    }

    walk(root, 0)
}

private fun tryInvokeProcessAwareMember(node: Any, process: Process, depth: Int): Boolean {
    val methods = node::class.java.methods
        .asSequence()
        .filter { method -> Modifier.isPublic(method.modifiers) }
        .sortedWith(compareByDescending(
            { relevanceScore(it.name) },
            { it.parameterCount },
        ))

    for (method in methods) {
        val nameScore = relevanceScore(method.name)
        if (nameScore == 0 && method.name != "getToolRegistry") continue

        val parameterTypes = method.parameterTypes
        when {
            parameterTypes.size == 1 && acceptsProcess(parameterTypes[0]) -> {
                method.isAccessible = true
                runCatching { method.invoke(node, process) }.getOrNull()?.let { return true }
            }
            parameterTypes.size == 1 && isFunctionType(parameterTypes[0]) -> {
                method.isAccessible = true
                val nestedLambda = buildNestedLambda(process)
                runCatching { method.invoke(node, nestedLambda) }.getOrNull()?.let { return true }
            }
            parameterTypes.isEmpty() && nameScore > 0 -> {
                method.isAccessible = true
                val nested = runCatching { method.invoke(node) }.getOrNull() ?: continue
                if (nested !== node && tryInvokeProcessAwareMember(nested, process, depth + 1)) {
                    return true
                }
            }
            parameterTypes.size == 1 && parameterTypes[0].isAssignableFrom(Any::class.java) && nameScore > 0 -> {
                method.isAccessible = true
                runCatching { method.invoke(node, process) }.getOrNull()?.let { return true }
            }
        }
    }

    return false
}

private fun buildNestedLambda(process: Process): (Any?) -> Unit = { nested ->
    if (nested != null) {
        installMcpTools(nested, process)
    }
}

private fun extractNestedCandidates(node: Any): List<Any?> {
    val candidates = mutableListOf<Any?>()
    val methods = node::class.java.methods
    val fields = node::class.java.fields

    for (method in methods) {
        if (method.parameterCount != 0) continue
        if (relevanceScore(method.name) == 0 && method.name != "getToolRegistry") continue
        method.isAccessible = true
        candidates += runCatching { method.invoke(node) }.getOrNull()
    }

    for (field in fields) {
        if (relevanceScore(field.name) == 0) continue
        field.isAccessible = true
        candidates += runCatching { field.get(node) }.getOrNull()
    }

    val companion = runCatching {
        val companionField = node::class.java.getDeclaredField("Companion")
        companionField.isAccessible = true
        companionField.get(null)
    }.getOrNull()
    if (companion != null) {
        candidates += companion
    }

    return candidates
}

private fun acceptsProcess(parameterType: Class<*>): Boolean {
    return parameterType.isAssignableFrom(Process::class.java) ||
        Process::class.java.isAssignableFrom(parameterType) ||
        parameterType == Any::class.java
}

private fun isFunctionType(parameterType: Class<*>): Boolean {
    return parameterType.name.startsWith("kotlin.jvm.functions.Function1")
}

private fun relevanceScore(name: String): Int {
    val lower = name.lowercase()
    return when {
        "mcp" in lower -> 4
        "tool" in lower -> 3
        "registry" in lower -> 2
        "transport" in lower -> 2
        "stdio" in lower -> 2
        "process" in lower -> 1
        else -> 0
    }
}
