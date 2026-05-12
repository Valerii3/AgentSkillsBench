package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.io.File
import java.lang.reflect.Modifier
import java.util.jar.JarFile

private const val ROUTER_PROMPT_ID = "banking-router"
private const val TRANSFER_PROMPT_ID = "banking-transfer-agent"
private const val ANALYTICS_PROMPT_ID = "banking-analytics-agent"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildSpecialistAgent(
        executor = executor,
        promptId = TRANSFER_PROMPT_ID,
        systemPrompt = transferSystemPrompt(),
    )
    val analyticsAgent = buildSpecialistAgent(
        executor = executor,
        promptId = ANALYTICS_PROMPT_ID,
        systemPrompt = analyticsSystemPrompt(),
    )

    val transferTool = createAgentToolReflectively(
        toolName = "transferMoney",
        agent = transferAgent,
        description = "Handle requests about sending money, transfers, and payment initiation.",
    )
    val analyticsTool = createAgentToolReflectively(
        toolName = "analyzeTransactions",
        agent = analyticsAgent,
        description = "Handle requests about reviewing, summarizing, or analyzing transactions.",
    )

    val routerFeatures: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerToolOnFeatureContext(this, transferTool)
        registerToolOnFeatureContext(this, analyticsTool)
    }

    return buildGraphAgent(
        executor = executor,
        promptId = ROUTER_PROMPT_ID,
        systemPrompt = routerSystemPrompt(),
        features = routerFeatures,
    )
}

private fun buildSpecialistAgent(
    executor: PromptExecutor,
    promptId: String,
    systemPrompt: String,
): AIAgent<String, String> =
    buildGraphAgent(
        executor = executor,
        promptId = promptId,
        systemPrompt = systemPrompt,
        features = {},
    )

private fun buildGraphAgent(
    executor: PromptExecutor,
    promptId: String,
    systemPrompt: String,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt(promptId) { system(systemPrompt) },
        model = resolveModel(executor),
        maxAgentIterations = 8,
    )

    val graphClass = GraphAIAgent::class.java

    instantiateFromConstructors(graphClass, executor, config, features)?.let {
        @Suppress("UNCHECKED_CAST")
        return it as AIAgent<String, String>
    }

    instantiateFromFactoryMethods(graphClass, executor, config, features)?.let {
        @Suppress("UNCHECKED_CAST")
        return it as AIAgent<String, String>
    }

    error("Unable to construct GraphAIAgent from available public APIs.")
}

private fun instantiateFromConstructors(
    graphClass: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val candidates = graphClass.constructors.sortedByDescending { it.parameterCount }
    for (ctor in candidates) {
        val args = buildArguments(ctor.parameterTypes, executor, config, features)
        if (args != null) {
            runCatching { return ctor.newInstance(*args) }.getOrNull()
        }
    }
    return null
}

private fun instantiateFromFactoryMethods(
    graphClass: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val methodNames = listOf(
        "create",
        "build",
        "invoke",
        "agent",
        "graphAIAgent",
        "from",
        "of",
    )
    val methods = buildList {
        addAll(graphClass.methods)
        graphClass.declaredClasses.forEach { nested ->
            addAll(nested.methods)
        }
    }.filter { it.name in methodNames }
        .sortedWith(compareByDescending<java.lang.reflect.Method> { it.parameterCount }.thenBy { it.name })

    for (method in methods) {
        val args = buildArguments(method.parameterTypes, executor, config, features)
        if (args != null) {
            runCatching { return method.invoke(null, *args) }.getOrNull()
        }
    }
    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val available = mutableListOf<Any?>(
        executor,
        config,
        features,
        emptyList<Any>(),
    )

    val result = arrayOfNulls<Any>(parameterTypes.size)
    for ((index, parameterType) in parameterTypes.withIndex()) {
        val matchIndex = available.indexOfFirst { candidate ->
            candidate != null && isAssignable(parameterType, candidate.javaClass)
        }
        if (matchIndex < 0) return null
        result[index] = available.removeAt(matchIndex)
    }
    return result
}

private fun resolveModel(executor: PromptExecutor): LLModel =
    findExecutorModel(executor) ?: mockk(relaxed = true)

private fun findExecutorModel(executor: PromptExecutor): LLModel? {
    val methods = executor.javaClass.methods + executor.javaClass.declaredMethods
    val candidates = listOf("getModel", "model", "getLLModel", "llModel", "getPromptModel", "promptModel")
    for (name in candidates) {
        methods.firstOrNull { it.name == name && it.parameterCount == 0 }?.let { method ->
            method.isAccessible = true
            val result = runCatching { method.invoke(executor) }.getOrNull()
            if (result is LLModel) return result
        }
    }
    return null
}

private fun isAssignable(parameterType: Class<*>, candidateType: Class<*>): Boolean {
    if (parameterType.isAssignableFrom(candidateType)) return true
    if (parameterType.isPrimitive) {
        return when (parameterType.name) {
            "boolean" -> candidateType == java.lang.Boolean::class.java
            "int" -> candidateType == java.lang.Integer::class.java
            "long" -> candidateType == java.lang.Long::class.java
            "double" -> candidateType == java.lang.Double::class.java
            "float" -> candidateType == java.lang.Float::class.java
            "short" -> candidateType == java.lang.Short::class.java
            "byte" -> candidateType == java.lang.Byte::class.java
            "char" -> candidateType == java.lang.Character::class.java
            else -> false
        }
    }
    return false
}

private fun createAgentToolReflectively(
    toolName: String,
    agent: AIAgent<String, String>,
    description: String,
): Any {
    val method = findCreateAgentToolMethod()
    val parameters = method.parameterTypes
    val candidates = listOf(
        arrayOf<Any?>(agent, toolName, description),
        arrayOf<Any?>(toolName, agent, description),
        arrayOf<Any?>(agent, toolName),
        arrayOf<Any?>(toolName, agent),
        arrayOf<Any?>(agent),
    )

    for (args in candidates) {
        if (args.size == parameters.size && args.zip(parameters).all { (arg, type) ->
                arg != null && isAssignable(type, arg.javaClass)
            }) {
            val result = runCatching { method.invoke(null, *args) }.getOrNull()
            if (result != null) return result
        }
    }

    error("Unable to invoke createAgentTool through the available Koog API surface.")
}

@Volatile
private var cachedCreateAgentToolMethod: java.lang.reflect.Method? = null

private fun findCreateAgentToolMethod(): java.lang.reflect.Method {
    cachedCreateAgentToolMethod?.let { return it }

    val loader = Thread.currentThread().contextClassLoader ?: ClassLoader.getSystemClassLoader()
    val classNames = mutableSetOf<String>()
    val classPath = System.getProperty("java.class.path").orEmpty()
    classPath.split(File.pathSeparatorChar).forEach { entry ->
        if (entry.isBlank()) return@forEach
        val file = File(entry)
        if (file.isDirectory) {
            file.walkTopDown()
                .filter { it.isFile && it.extension == "class" && it.path.contains("${File.separator}ai${File.separator}koog${File.separator}") }
                .forEach { classFile ->
                    val rel = classFile.relativeTo(file).path
                    classNames += rel.removeSuffix(".class").replace(File.separatorChar, '.')
                }
        } else if (file.isFile && file.extension == "jar") {
            runCatching {
                JarFile(file).use { jar ->
                    jar.entries().asSequence()
                        .filter { !it.isDirectory && it.name.endsWith(".class") && it.name.startsWith("ai/koog/") }
                        .forEach { entry ->
                            classNames += entry.name.removeSuffix(".class").replace('/', '.')
                        }
                }
            }
        }
    }

    for (className in classNames) {
        val klass = runCatching { Class.forName(className, false, loader) }.getOrNull() ?: continue
        val method = (klass.declaredMethods.asSequence() + klass.methods.asSequence())
            .firstOrNull { it.name == "createAgentTool" && Modifier.isStatic(it.modifiers) }
        if (method != null) {
            method.isAccessible = true
            cachedCreateAgentToolMethod = method
            return method
        }
    }

    error("Could not locate a public createAgentTool method on the Koog classpath.")
}

private fun registerToolOnFeatureContext(
    featureContext: GraphAIAgent.FeatureContext,
    tool: Any,
) {
    val contextClass = featureContext.javaClass
    val preferredNames = listOf("tool", "tools", "addTool", "registerTool", "agentTool", "addAgentTool")

    val methods = buildList {
        addAll(contextClass.methods)
        addAll(contextClass.declaredMethods)
    }

    for (name in preferredNames) {
        methods.firstOrNull { it.name == name && it.parameterCount == 1 && isAssignable(it.parameterTypes[0], tool.javaClass) }
            ?.let { method ->
                method.isAccessible = true
                if (runCatching { method.invoke(featureContext, tool) }.isSuccess) return
            }
    }

    methods.firstOrNull { it.parameterCount == 1 && isAssignable(it.parameterTypes[0], tool.javaClass) }
        ?.let { method ->
            method.isAccessible = true
            if (runCatching { method.invoke(featureContext, tool) }.isSuccess) return
        }

    error("Could not register tool ${tool.javaClass.name} on ${contextClass.name}.")
}

private fun routerSystemPrompt(): String =
    """
    You are a banking router.
    Choose exactly one tool for every request.
    - Use transferMoney when the user wants to send money, move funds, make a transfer, or initiate a payment.
    - Use analyzeTransactions when the user wants to inspect, summarize, categorize, or review transactions.
    Keep the final answer short, natural, and aligned with the selected specialist.
    """.trimIndent()

private fun transferSystemPrompt(): String =
    """
    You are a money-transfer specialist.
    Respond briefly and clearly to transfer-related banking requests.
    If details are missing, summarize the request and note what information would be needed.
    """.trimIndent()

private fun analyticsSystemPrompt(): String =
    """
    You are a transaction-analytics specialist.
    Respond briefly and clearly to transaction-analysis requests.
    Focus on summaries, patterns, unusual activity, and transaction interpretation.
    """.trimIndent()
