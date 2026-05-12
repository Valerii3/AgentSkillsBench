package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.File
import java.util.jar.JarFile

private const val TRANSFER_TOOL_NAME = "transferMoney"
private const val ANALYTICS_TOOL_NAME = "analyzeTransactions"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgentConfig = buildAgentConfig(
        executor = executor,
        promptName = TRANSFER_TOOL_NAME,
        systemPrompt = """
            You are a specialized banking assistant for money transfers.
            Interpret the request and answer with a short natural language confirmation or next step.
        """.trimIndent(),
    )
    val analyticsAgentConfig = buildAgentConfig(
        executor = executor,
        promptName = ANALYTICS_TOOL_NAME,
        systemPrompt = """
            You are a specialized banking analyst.
            Interpret transaction-analysis requests and answer with a short natural language summary.
        """.trimIndent(),
    )
    val routerAgentConfig = buildAgentConfig(
        executor = executor,
        promptName = "task10-banking-router",
        systemPrompt = """
            You are a banking router agent.
            Decide whether the user request is about sending money or analyzing transactions.
            If it is about sending money, use the transferMoney tool with the full request.
            If it is about transaction analytics, use the analyzeTransactions tool with the full request.
            After the tool result, reply with one short natural language sentence.
        """.trimIndent(),
    )
    val transferAgent = instantiateAgent(
        agentType = AIAgent::class.java,
        executor = executor,
        config = transferAgentConfig,
        agentName = TRANSFER_TOOL_NAME,
    )
    val analyticsAgent = instantiateAgent(
        agentType = AIAgent::class.java,
        executor = executor,
        config = analyticsAgentConfig,
        agentName = ANALYTICS_TOOL_NAME,
    )

    val transferTool = buildAgentTool(
        agent = transferAgent,
        toolName = TRANSFER_TOOL_NAME,
        description = "Handle requests that send money between accounts.",
    )
    val analyticsTool = buildAgentTool(
        agent = analyticsAgent,
        toolName = ANALYTICS_TOOL_NAME,
        description = "Handle requests that analyze transaction history.",
    )

    val routerAgent = instantiateAgent(
        agentType = GraphAIAgent::class.java,
        executor = executor,
        config = routerAgentConfig,
        agentName = "task10-banking-router",
        featureContextInstaller = { ctx ->
            if (ctx is GraphAIAgent.FeatureContext) {
                with(ctx) {
                    installExtraFeatures()
                }
            }
        },
    )

    attachTool(routerAgent, transferTool)
    attachTool(routerAgent, analyticsTool)

    @Suppress("UNCHECKED_CAST")
    return routerAgent as AIAgent<String, String>
}

private fun buildAgentConfig(
    executor: PromptExecutor?,
    promptName: String,
    systemPrompt: String,
): AIAgentConfig {
    val promptValue = prompt(promptName) {
        system(systemPrompt)
    }
    return instantiateByHeuristics(
        targetType = AIAgentConfig::class.java,
        candidates = listOf(
            promptValue,
            promptName,
            12,
            extractExecutorModel(executor),
        ),
        preferredStrings = listOf(promptName),
    )
}

private fun buildAgentTool(
    agent: Any,
    toolName: String,
    description: String,
): Any {
    val candidateClasses = discoverKoogClasses()
    val methods = candidateClasses.asSequence()
        .flatMap { clazz -> clazz.declaredMethods.asSequence() }
        .filter { it.name == "createAgentTool" }
        .sortedWith(compareBy({ it.parameterCount }, { it.declaringClass.name }))
        .toList()

    for (method in methods) {
        method.isAccessible = true
        val args = buildArguments(
            parameters = method.parameterTypes,
            parameterNames = method.parameters.map { it.name },
            candidates = listOf(agent, toolName, description),
            preferredStrings = listOf(toolName, description),
        ) ?: continue

        runCatching {
            return method.invoke(null, *args)
        }
    }

    return agent
}

private fun attachTool(target: Any, tool: Any) {
    val methods = target.javaClass.methods + target.javaClass.declaredMethods
    val registerCandidates = methods
        .asSequence()
        .filter {
            it.name.contains("tool", ignoreCase = true) &&
                it.parameterCount == 1
        }
        .sortedWith(compareBy({ it.parameterTypes[0].name }, { it.name }))
        .toList()

    for (method in registerCandidates) {
        method.isAccessible = true
        val parameterType = method.parameterTypes[0]
        if (parameterType.isAssignableFrom(tool.javaClass) || parameterType.isInstance(tool)) {
            runCatching {
                method.invoke(target, tool)
                return
            }
        }
        if (Collection::class.java.isAssignableFrom(parameterType) || parameterType.isArray) {
            runCatching {
                val payload = if (parameterType.isArray) {
                    java.lang.reflect.Array.newInstance(parameterType.componentType, 1).also { array ->
                        java.lang.reflect.Array.set(array, 0, tool)
                    }
                } else {
                    listOf(tool)
                }
                method.invoke(target, payload)
                return
            }
        }
    }
}

private fun <T : Any> instantiateAgent(
    agentType: Class<T>,
    executor: PromptExecutor,
    config: Any,
    agentName: String,
    featureContextInstaller: ((Any) -> Unit)? = null,
): T {
    val constructorCandidates = agentType.declaredConstructors
        .asSequence()
        .filterNot { ctor ->
            ctor.parameterTypes.any { it.name.contains("DefaultConstructorMarker") }
        }
        .sortedWith(compareBy({ it.parameterCount }, { it.toString() }))
        .toList()

    for (ctor in constructorCandidates) {
        ctor.isAccessible = true
        val args = buildArguments(
            parameters = ctor.parameterTypes,
            parameterNames = ctor.parameters.map { it.name },
            candidates = listOf(executor, config, agentName, featureContextInstaller),
            preferredStrings = listOf(agentName),
        ) ?: continue

        runCatching {
            @Suppress("UNCHECKED_CAST")
            return ctor.newInstance(*args) as T
        }
    }

    val staticFactories = agentType.methods.asSequence()
        .filter { it.modifiers and java.lang.reflect.Modifier.STATIC != 0 }
        .filter { it.returnType == agentType || agentType.isAssignableFrom(it.returnType) }
        .filter { method ->
            method.name.equals("create", ignoreCase = true) ||
                method.name.equals("build", ignoreCase = true) ||
                method.name.equals("invoke", ignoreCase = true) ||
                method.name.equals("of", ignoreCase = true) ||
                method.name.equals("from", ignoreCase = true)
        }
        .sortedWith(compareBy({ it.parameterCount }, { it.name }))
        .toList()

    for (method in staticFactories) {
        val args = buildArguments(
            parameters = method.parameterTypes,
            parameterNames = method.parameters.map { it.name },
            candidates = listOf(executor, config, agentName, featureContextInstaller),
            preferredStrings = listOf(agentName),
        ) ?: continue

        runCatching {
            @Suppress("UNCHECKED_CAST")
            return method.invoke(null, *args) as T
        }
    }

    val discoveredFactories = discoverKoogClasses().asSequence()
        .flatMap { clazz -> clazz.declaredMethods.asSequence() }
        .filter { it.modifiers and java.lang.reflect.Modifier.STATIC != 0 }
        .filter { it.returnType == agentType || agentType.isAssignableFrom(it.returnType) }
        .sortedWith(compareBy({ it.parameterCount }, { it.name }, { it.declaringClass.name }))
        .toList()

    for (method in discoveredFactories) {
        val args = buildArguments(
            parameters = method.parameterTypes,
            parameterNames = method.parameters.map { it.name },
            candidates = listOf(executor, config, agentName, featureContextInstaller),
            preferredStrings = listOf(agentName),
        ) ?: continue

        runCatching {
            @Suppress("UNCHECKED_CAST")
            return method.invoke(null, *args) as T
        }
    }

    error("Unable to instantiate ${agentType.name}")
}

private fun instantiateByHeuristics(
    targetType: Class<out Any>,
    candidates: List<Any?>,
    preferredStrings: List<String> = emptyList(),
): AIAgentConfig {
    val constructors = targetType.declaredConstructors
        .asSequence()
        .filterNot { ctor ->
            ctor.parameterTypes.any { it.name.contains("DefaultConstructorMarker") }
        }
        .sortedWith(compareBy({ it.parameterCount }, { it.toString() }))
        .toList()

    for (ctor in constructors) {
        ctor.isAccessible = true
        val args = buildArguments(
            parameters = ctor.parameterTypes,
            parameterNames = ctor.parameters.map { it.name },
            candidates = candidates,
            preferredStrings = preferredStrings,
        ) ?: continue

        runCatching {
            return ctor.newInstance(*args) as AIAgentConfig
        }
    }

    error("Unable to instantiate ${targetType.name}")
}

private fun extractExecutorModel(executor: PromptExecutor?): Any? {
    if (executor == null) return null

    val accessorNames = listOf(
        "getModel",
        "getLLModel",
        "getLlModel",
        "getDefaultModel",
        "model",
        "llModel",
        "defaultModel",
    )

    for (name in accessorNames) {
        val method = runCatching {
            executor.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 0 }
        }.getOrNull()
        if (method != null) {
            runCatching {
                method.isAccessible = true
                return method.invoke(executor)
            }
        }
    }

    val modelMethod = runCatching {
        executor.javaClass.methods.firstOrNull { method ->
            method.parameterCount == 0 && method.returnType.name.contains("Model", ignoreCase = true)
        }
    }.getOrNull()
    if (modelMethod != null) {
        runCatching {
            modelMethod.isAccessible = true
            return modelMethod.invoke(executor)
        }
    }

    for (fieldName in accessorNames) {
        val field = runCatching {
            executor.javaClass.declaredFields.firstOrNull { it.name == fieldName }
        }.getOrNull()
        if (field != null) {
            runCatching {
                field.isAccessible = true
                return field.get(executor)
            }
        }
    }

    return null
}

private fun buildArguments(
    parameters: Array<Class<*>>,
    parameterNames: List<String>,
    candidates: List<Any?>,
    preferredStrings: List<String>,
): Array<Any?>? {
    val result = arrayOfNulls<Any?>(parameters.size)
    val used = BooleanArray(candidates.size)

    fun takeCandidate(index: Int): Any? {
        used[index] = true
        return candidates[index]
    }

    for (index in parameters.indices) {
        val paramType = parameters[index]
        val paramName = parameterNames.getOrNull(index)?.takeIf { it != "arg${index}" }
        var matched: Any? = null

        for (candidateIndex in candidates.indices) {
            if (used[candidateIndex]) continue
            val candidate = candidates[candidateIndex]
            if (candidate != null && matches(paramType, candidate)) {
                matched = takeCandidate(candidateIndex)
                break
            }
        }

        if (matched == null && paramType == String::class.java) {
            val preferred = preferredStrings.firstOrNull { preferredValue ->
                paramName?.contains(preferredValue, ignoreCase = true) == true
            } ?: preferredStrings.firstOrNull()
            if (preferred != null) {
                matched = preferred
            } else {
                matched = parameterNames.getOrNull(index) ?: ""
            }
        }

        if (matched == null && (paramType == Int::class.javaPrimitiveType || paramType == Int::class.javaObjectType)) {
            val iterationHint = paramName?.contains("iteration", ignoreCase = true) == true ||
                paramName?.contains("max", ignoreCase = true) == true
            matched = if (iterationHint) 12 else 0
        }

        if (matched == null && (paramType == Boolean::class.javaPrimitiveType || paramType == Boolean::class.javaObjectType)) {
            matched = false
        }

        if (matched == null && paramType.isEnum) {
            matched = paramType.enumConstants.firstOrNull()
        }

        if (matched == null && !paramType.isPrimitive) {
            matched = null
        }

        if (matched == null && paramType.isPrimitive) {
            return null
        }

        result[index] = matched
    }

    return result
}

private fun matches(paramType: Class<*>, candidate: Any): Boolean {
    return when (paramType) {
        java.lang.Integer.TYPE, Int::class.javaObjectType -> candidate is Int
        java.lang.Long.TYPE, Long::class.javaObjectType -> candidate is Long
        java.lang.Boolean.TYPE, Boolean::class.javaObjectType -> candidate is Boolean
        java.lang.Double.TYPE, Double::class.javaObjectType -> candidate is Double
        java.lang.Float.TYPE, Float::class.javaObjectType -> candidate is Float
        java.lang.Short.TYPE, Short::class.javaObjectType -> candidate is Short
        java.lang.Byte.TYPE, Byte::class.javaObjectType -> candidate is Byte
        java.lang.Character.TYPE, Char::class.javaObjectType -> candidate is Char
        else -> paramType.isInstance(candidate) || paramType.isAssignableFrom(candidate.javaClass)
    }
}

private fun discoverKoogClasses(): List<Class<*>> {
    val sourceLocation = AIAgent::class.java.protectionDomain.codeSource?.location ?: return emptyList()
    val uri = runCatching { sourceLocation.toURI() }.getOrNull() ?: return emptyList()
    val file = File(uri)

    return if (file.isDirectory) {
        file.walkTopDown()
            .filter { it.isFile && it.extension == "class" }
            .mapNotNull { classFile ->
                val relative = classFile.relativeTo(file).invariantSeparatorsPath.removeSuffix(".class")
                if (!relative.startsWith("ai/koog/")) return@mapNotNull null
                val className = relative.replace('/', '.')
                runCatching { Class.forName(className) }.getOrNull()
            }
            .toList()
    } else if (file.extension == "jar") {
        JarFile(file).use { jar ->
            jar.entries().asSequence()
                .filter { !it.isDirectory && it.name.endsWith(".class") && it.name.startsWith("ai/koog/") }
                .mapNotNull { entry ->
                    val className = entry.name.removeSuffix(".class").replace('/', '.')
                    runCatching { Class.forName(className) }.getOrNull()
                }
                .toList()
        }
    } else {
        emptyList()
    }
}
