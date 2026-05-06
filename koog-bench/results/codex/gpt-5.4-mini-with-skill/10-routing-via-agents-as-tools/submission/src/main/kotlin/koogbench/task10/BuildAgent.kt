package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.jar.JarFile

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildSpecialistAgent(
        executor = executor,
        systemPrompt = """
            You are a banking transfer specialist.
            Respond briefly and naturally to requests about sending or moving money.
            Do not mention internal tools or implementation details.
        """.trimIndent(),
    )

    val analyticsAgent = buildSpecialistAgent(
        executor = executor,
        systemPrompt = """
            You are a transaction analytics specialist.
            Respond briefly and naturally to requests about analyzing transactions, balances, or account activity.
            Do not mention internal tools or implementation details.
        """.trimIndent(),
    )

    val transferTool = createAgentTool(transferAgent, "transferMoney")
    val analyticsTool = createAgentTool(analyticsAgent, "analyzeTransactions")

    return buildRouterAgent(
        executor = executor,
        installExtraFeatures = installExtraFeatures,
        tools = listOf(transferTool, analyticsTool),
    )
}

private fun buildSpecialistAgent(
    executor: PromptExecutor,
    systemPrompt: String,
): AIAgent<String, String> = buildKoogAgent(
    executor = executor,
    systemPrompt = systemPrompt,
    tools = emptyList(),
    installExtraFeatures = {},
)

private fun buildRouterAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    tools: List<Any>,
): AIAgent<String, String> = buildKoogAgent(
    executor = executor,
    systemPrompt = """
        You are a banking router.
        Route each request to exactly one specialist tool.

        Use transferMoney for requests about sending, moving, or transferring money.
        Use analyzeTransactions for requests about reviewing or analyzing transactions.

        After the tool returns, give a short natural-language answer.
        Do not expose tool names or internal reasoning unless the user explicitly asks.
    """.trimIndent(),
    tools = tools,
    installExtraFeatures = installExtraFeatures,
)

private fun buildKoogAgent(
    executor: PromptExecutor,
    systemPrompt: String,
    tools: List<Any>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val builder = newAgentBuilder()
    val featuresInstalled = configureBuilder(
        builder = builder,
        executor = executor,
        systemPrompt = systemPrompt,
        tools = tools,
        installExtraFeatures = installExtraFeatures,
    )
    val agent = buildFromBuilder(builder)
    if (!featuresInstalled) {
        invokeCompatibleMethod(
            target = agent,
            names = listOf("installExtraFeatures", "installFeatures", "features", "featureContext"),
            arg = installExtraFeatures,
        )
    }
    return agent
}

private fun newAgentBuilder(): Any {
    val candidates = listOf(
        "ai.koog.agents.core.agent.AIAgent",
        "ai.koog.agents.core.agent.GraphAIAgent",
    )

    for (className in candidates) {
        val clazz = runCatching { Class.forName(className) }.getOrNull() ?: continue
        val builderMethod = clazz.methods.firstOrNull {
            Modifier.isStatic(it.modifiers) &&
                it.name == "builder" &&
                it.parameterCount == 0
        }
        if (builderMethod != null) {
            return builderMethod.invoke(null)
        }
    }

    error("Unable to locate a Koog agent builder on AIAgent or GraphAIAgent")
}

private fun configureBuilder(
    builder: Any,
    executor: PromptExecutor,
    systemPrompt: String,
    tools: List<Any>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Boolean {
    invokeCompatibleMethod(builder, listOf("promptExecutor", "executor"), executor)

    invokeCompatibleMethod(builder, listOf("systemPrompt", "prompt", "systemMessage"), systemPrompt)

    tools.forEach { tool ->
        if (
            invokeCompatibleMethod(builder, listOf("tool", "addTool", "registerTool"), tool) == null &&
            invokeCompatibleMethod(builder, listOf("tools"), listOf(tool)) == null &&
            invokeCompatibleMethod(builder, listOf("toolRegistry", "registry"), tool) == null
        ) {
            error("Unable to register tool ${tool::class.java.name} on builder ${builder::class.java.name}")
        }
    }

    return invokeCompatibleMethod(builder, listOf("installExtraFeatures", "installFeatures", "features", "featureContext"), installExtraFeatures) != null
}

private fun buildFromBuilder(builder: Any): AIAgent<String, String> {
    val buildMethod = builder::class.java.methods.firstOrNull {
        !Modifier.isStatic(it.modifiers) &&
            it.parameterCount == 0 &&
            it.name in setOf("build", "create", "invoke")
    } ?: error("Unable to find build method on ${builder::class.java.name}")

    @Suppress("UNCHECKED_CAST")
    return buildMethod.invoke(builder) as AIAgent<String, String>
}

private fun createAgentTool(agent: AIAgent<String, String>, toolName: String): Any {
    val directCandidates = buildList {
        addAll(agent::class.java.methods.asList())
        addAll(agent::class.java.declaredMethods.asList())
    }.distinctBy { methodSignature(it) }

    for (method in directCandidates) {
        if (method.name != "createAgentTool") {
            continue
        }
        runCatching {
            method.isAccessible = true
            return invokeExecutable(method, agent, toolName)
        }
    }

    val scannedMethod = findStaticOrInstanceMethodByName("createAgentTool")
        ?: error("Unable to locate createAgentTool on the Koog classpath")

    return invokeExecutable(scannedMethod, agent, toolName)
}

private fun findStaticOrInstanceMethodByName(name: String): Method? {
    val loader = Thread.currentThread().contextClassLoader ?: ClassLoader.getSystemClassLoader()
    for (className in candidateClassNames()) {
        val clazz = runCatching { Class.forName(className, false, loader) }.getOrNull() ?: continue
        val method = clazz.declaredMethods.firstOrNull { it.name == name }
            ?: clazz.methods.firstOrNull { it.name == name }
            ?: continue
        method.isAccessible = true
        return method
    }
    return null
}

private fun candidateClassNames(): List<String> {
    val result = linkedSetOf<String>()
    val classPath = System.getProperty("java.class.path").orEmpty()
    if (classPath.isBlank()) {
        return emptyList()
    }

    for (entry in classPath.split(File.pathSeparatorChar)) {
        if (entry.isBlank()) {
            continue
        }
        val file = File(entry)
        when {
            file.isDirectory -> file.walkTopDown()
                .filter { it.isFile && it.extension == "class" }
                .forEach { classFile ->
                    val relative = classFile.relativeTo(file).path
                    if (relative.startsWith("ai${File.separatorChar}koog${File.separatorChar}")) {
                        result += relative.removeSuffix(".class").replace(File.separatorChar, '.')
                    }
                }

            file.isFile && file.extension == "jar" -> runCatching {
                JarFile(file).use { jar ->
                    val entries = jar.entries()
                    while (entries.hasMoreElements()) {
                        val entryName = entries.nextElement().name
                        if (entryName.startsWith("ai/koog/") && entryName.endsWith(".class")) {
                            result += entryName.removeSuffix(".class").replace('/', '.')
                        }
                    }
                }
            }
        }
    }

    return result.toList()
}

private fun invokeCompatibleMethod(target: Any, names: List<String>, arg: Any): Any? {
    val methods = buildList {
        addAll(target::class.java.methods.asList())
        addAll(target::class.java.declaredMethods.asList())
    }

    for (method in methods) {
        if (method.name !in names) {
            continue
        }
        val parameters = method.parameters
        val invocationArgs = buildInvocationArgs(parameters, arg) ?: continue
        method.isAccessible = true
        return runCatching { method.invoke(target, *invocationArgs) }.getOrNull()
    }
    return null
}

private fun buildInvocationArgs(parameters: Array<java.lang.reflect.Parameter>, arg: Any): Array<Any?>? {
    if (parameters.isEmpty()) {
        return null
    }

    if (parameters.size == 1) {
        val parameterType = parameters[0].type
        if (parameterType.isArray && arg is List<*>) {
            val componentType = parameterType.componentType
            val array = java.lang.reflect.Array.newInstance(componentType, arg.size)
            arg.forEachIndexed { index, item ->
                java.lang.reflect.Array.set(array, index, item)
            }
            @Suppress("UNCHECKED_CAST")
            return arrayOf(array as Any)
        }
        return if (isCompatible(parameterType, arg)) {
            arrayOf(arg)
        } else {
            null
        }
    }

    if (parameters.size == 2 && arg is List<*>) {
        val first = parameters[0].type
        val second = parameters[1].type
        if (Collection::class.java.isAssignableFrom(first) && Collection::class.java.isAssignableFrom(second)) {
            return arrayOf(arg, emptyList<Any?>())
        }
    }

    return if (parameters.size == 1 && isCompatible(parameters[0].type, arg)) {
        arrayOf(arg)
    } else {
        null
    }
}

private fun invokeExecutable(executable: Executable, receiver: Any, toolName: String): Any {
    val args = buildExecutableArgs(executable.parameters, receiver, toolName)
    executable.isAccessible = true
    return when (executable) {
        is Method -> executable.invoke(if (Modifier.isStatic(executable.modifiers)) null else receiver, *args)
        is Constructor<*> -> executable.newInstance(*args)
        else -> error("Unsupported executable type: ${executable::class.java.name}")
    }
}

private fun buildExecutableArgs(
    parameters: Array<java.lang.reflect.Parameter>,
    receiver: Any,
    toolName: String,
): Array<Any?> {
    val args = ArrayList<Any?>(parameters.size)
    var stringCount = 0

    for (parameter in parameters) {
        val type = wrap(parameter.type)
        when {
            type.isAssignableFrom(receiver::class.java) -> args.add(receiver)
            type.isAssignableFrom(AIAgent::class.java) -> args.add(receiver)
            type == String::class.java -> {
                args.add(if (stringCount++ == 0) toolName else "Request")
            }
            type.name == "kotlin.jvm.functions.Function1" ||
                type.name == "kotlin.Function1" -> args.add({ value: Any? -> value })
            type == Boolean::class.java -> args.add(false)
            type == java.lang.Boolean.TYPE -> args.add(false)
            type == Int::class.java || type == java.lang.Integer.TYPE -> args.add(0)
            type == Long::class.java || type == java.lang.Long.TYPE -> args.add(0L)
            type == Double::class.java || type == java.lang.Double.TYPE -> args.add(0.0)
            else -> args.add(null)
        }
    }

    return args.toTypedArray()
}

private fun isCompatible(parameterType: Class<*>, arg: Any): Boolean {
    val wrapped = wrap(parameterType)
    return wrapped.isAssignableFrom(arg::class.java) || wrapped.isAssignableFrom(AIAgent::class.java)
}

private fun wrap(type: Class<*>): Class<*> = when (type) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    else -> type
}

private fun methodSignature(method: Method): String =
    buildString {
        append(method.name)
        append('(')
        append(method.parameterTypes.joinToString(",") { it.name })
        append(')')
    }
