package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.IllegalStateException
import java.lang.reflect.Array
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

private const val TRANSFER_TOOL_NAME = "transferMoney"
private const val ANALYTICS_TOOL_NAME = "analyzeTransactions"

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = createSpecializedAgent(
        executor = executor,
        agentId = TRANSFER_TOOL_NAME,
        systemPrompt = """
            You are a banking transfer specialist.
            Handle requests about sending, moving, or transferring money.
            Reply briefly and naturally.
        """.trimIndent(),
    )

    val analyticsAgent = createSpecializedAgent(
        executor = executor,
        agentId = ANALYTICS_TOOL_NAME,
        systemPrompt = """
            You are a transaction analytics specialist.
            Handle requests about reviewing, summarizing, or analyzing transactions.
            Reply briefly and naturally.
        """.trimIndent(),
    )

    val transferTool = createAgentTool(transferAgent, TRANSFER_TOOL_NAME, "Handle money transfer requests")
    val analyticsTool = createAgentTool(analyticsAgent, ANALYTICS_TOOL_NAME, "Handle transaction analysis requests")

    return createRouterAgent(
        executor = executor,
        routerPrompt = """
            You are a banking router.
            Decide whether the user request is about sending money or analyzing transactions.
            If it is about sending money, call the tool named transferMoney.
            If it is about analyzing transactions, call the tool named analyzeTransactions.
            After the tool result, return a short natural-language response.
        """.trimIndent(),
        installExtraFeatures = installExtraFeatures,
        tools = listOf(transferTool, analyticsTool),
    )
}

private fun createSpecializedAgent(
    executor: PromptExecutor,
    agentId: String,
    systemPrompt: String,
): AIAgent<String, String> {
    val promptValue = prompt(agentId) {
        system(systemPrompt)
    }

    val configValue = buildAgentConfig(agentId, promptValue, systemPrompt)
    return instantiateGraphAgent(
        executor = executor,
        agentId = agentId,
        systemPrompt = systemPrompt,
        promptValue = promptValue,
        configValue = configValue,
        installExtraFeatures = {},
        tools = emptyList(),
    )
}

private fun createRouterAgent(
    executor: PromptExecutor,
    routerPrompt: String,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    tools: List<Any>,
): AIAgent<String, String> {
    val promptValue = prompt("bank-router") {
        system(routerPrompt)
    }

    val configValue = buildAgentConfig("bank-router", promptValue, routerPrompt)
    val routerSetup: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        tools.forEach { registerToolReflectively(this, it) }
    }

    return instantiateGraphAgent(
        executor = executor,
        agentId = "bank-router",
        systemPrompt = routerPrompt,
        promptValue = promptValue,
        configValue = configValue,
        installExtraFeatures = routerSetup,
        tools = tools,
    )
}

private fun buildAgentConfig(
    agentId: String,
    promptValue: Any,
    systemPrompt: String,
): Any? {
    val configClass = runCatching {
        Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig")
    }.getOrNull() ?: return null

    val candidates = listOf(
        promptValue,
        systemPrompt,
        agentId,
        defaultValueFor(configClass),
    ).filterNotNull()

    for (ctor in configClass.constructors) {
        val args = buildArguments(ctor.parameterTypes, ctor.parameterTypes.toList(), candidates, emptyList())
        if (args != null) {
            return runCatching {
                ctor.newInstance(*args)
            }.getOrNull()
        }
    }

    return null
}

private fun instantiateGraphAgent(
    executor: PromptExecutor,
    agentId: String,
    systemPrompt: String,
    promptValue: Any,
    configValue: Any?,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    tools: List<Any>,
): AIAgent<String, String> {
    val graphClass = GraphAIAgent::class.java
    val candidateValues = listOfNotNull(
        executor,
        configValue,
        promptValue,
        systemPrompt,
        agentId,
        installExtraFeatures,
        tools,
        tools.toTypedArray(),
    )

    val ctorResult = tryConstruct(graphClass.constructors.toList(), candidateValues, tools)
    if (ctorResult != null) {
        @Suppress("UNCHECKED_CAST")
        return ctorResult as AIAgent<String, String>
    }

    val methods = graphClass.methods.toList() + graphClass.declaredMethods.toList()
    for (method in methods) {
        if (!Modifier.isStatic(method.modifiers)) continue
        if (!AIAgent::class.java.isAssignableFrom(method.returnType) && !graphClass.isAssignableFrom(method.returnType)) continue
        val args = buildArguments(method.parameterTypes, method.genericParameterTypes.toList(), candidateValues, tools)
        if (args != null) {
            val instance = runCatching { method.invoke(null, *args) }.getOrNull() ?: continue
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }

    val companionName = "${graphClass.name}\$Companion"
    val companion = runCatching { Class.forName(companionName) }.getOrNull()?.let { companionClass ->
        val field = runCatching { graphClass.getDeclaredField("Companion") }.getOrNull()
        field?.isAccessible = true
        field?.get(null) ?: runCatching { companionClass.getDeclaredConstructor().newInstance() }.getOrNull()
    }

    if (companion != null) {
        for (method in companion::class.java.methods + companion::class.java.declaredMethods) {
            if (!AIAgent::class.java.isAssignableFrom(method.returnType) && !graphClass.isAssignableFrom(method.returnType)) continue
            val args = buildArguments(method.parameterTypes, method.genericParameterTypes.toList(), candidateValues, tools)
            if (args != null) {
                val instance = runCatching { method.invoke(companion, *args) }.getOrNull() ?: continue
                @Suppress("UNCHECKED_CAST")
                return instance as AIAgent<String, String>
            }
        }
    }

    throw IllegalStateException("Unable to construct GraphAIAgent with the available Koog API")
}

private fun tryConstruct(
    constructors: List<Constructor<*>>,
    candidateValues: List<Any>,
    tools: List<Any>,
): Any? {
    for (ctor in constructors) {
        if (!Modifier.isPublic(ctor.modifiers)) continue
        val args = buildArguments(ctor.parameterTypes, ctor.genericParameterTypes.toList(), candidateValues, tools)
        if (args != null) {
            return runCatching { ctor.newInstance(*args) }.getOrNull()
        }
    }
    return null
}

private fun createAgentTool(agent: Any, toolName: String, description: String): Any {
    val methods = agent::class.java.methods.toList() + agent::class.java.declaredMethods.toList()
    for (method in methods) {
        if (!method.name.contains("createAgentTool", ignoreCase = true)) continue
        val args = buildArguments(
            parameterTypes = method.parameterTypes,
            genericParameterTypes = method.genericParameterTypes.toList(),
            candidateValues = listOf(toolName, description, agent),
            tools = emptyList(),
        )
        if (args != null) {
            val result = runCatching {
                method.isAccessible = true
                method.invoke(agent, *args)
            }.getOrNull()
            if (result != null) return result
        }
    }

    throw IllegalStateException("Unable to create agent tool '$toolName'")
}

private fun registerToolReflectively(context: Any, tool: Any) {
    val methods = context::class.java.methods.toList() + context::class.java.declaredMethods.toList()
    for (method in methods) {
        if (method.name !in setOf("tool", "registerTool", "addTool", "installTool", "useTool")) continue
        val args = buildArguments(
            parameterTypes = method.parameterTypes,
            genericParameterTypes = method.genericParameterTypes.toList(),
            candidateValues = listOf(tool),
            tools = listOf(tool),
        )
        if (args != null) {
            val invoked = runCatching {
                method.isAccessible = true
                method.invoke(context, *args)
            }.getOrNull()
            if (invoked != null) return
        }
    }

    val fields = context::class.java.declaredFields.toList()
    for (field in fields) {
        if (!field.name.contains("tool", ignoreCase = true)) continue
        runCatching {
            field.isAccessible = true
            val value = field.get(context)
            when (value) {
                is MutableCollection<*> -> {
                    @Suppress("UNCHECKED_CAST")
                    (value as MutableCollection<Any>).add(tool)
                    return
                }
            }
        }
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    genericParameterTypes: List<java.lang.reflect.Type>,
    candidateValues: List<Any>,
    tools: List<Any>,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for (index in parameterTypes.indices) {
        val parameterType = parameterTypes[index]
        val value = pickValue(parameterType, candidateValues, tools, index)
        if (value == NoValue) return null
        args[index] = value
    }
    return args
}

private object NoValue

private fun pickValue(
    parameterType: Class<*>,
    candidateValues: List<Any>,
    tools: List<Any>,
    index: Int,
): Any? {
    for (candidate in candidateValues) {
        if (candidate != null && parameterType.isAssignableFrom(candidate.javaClass)) {
            return candidate
        }
        if (candidate != null && wrapsKotlinFunction(parameterType, candidate)) {
            return candidate
        }
    }

    if (parameterType.isPrimitive) {
        return defaultPrimitive(parameterType)
    }

    if (parameterType.isArray) {
        val componentType = parameterType.componentType
        val array = Array.newInstance(componentType, if (tools.isNotEmpty() && componentType.isAssignableFrom(tools.first().javaClass)) tools.size else 0)
        if (tools.isNotEmpty() && componentType.isAssignableFrom(tools.first().javaClass)) {
            for (i in tools.indices) {
                Array.set(array, i, tools[i])
            }
        }
        return array
    }

    if (Collection::class.java.isAssignableFrom(parameterType)) {
        return if (tools.isNotEmpty()) tools else emptyList<Any>()
    }

    if (Map::class.java.isAssignableFrom(parameterType)) {
        return emptyMap<Any, Any>()
    }

    if (parameterType.isInterface) {
        return defaultProxy(parameterType)
    }

    return when (parameterType.name) {
        "kotlin.Unit" -> Unit
        else -> NoValue
    }
}

private fun wrapsKotlinFunction(parameterType: Class<*>, candidate: Any): Boolean {
    val typeName = parameterType.name
    if (!typeName.startsWith("kotlin.jvm.functions.")) return false
    return candidate is Function<*>
}

private fun defaultPrimitive(type: Class<*>): Any {
    return when (type) {
        java.lang.Boolean.TYPE -> false
        java.lang.Byte.TYPE -> 0.toByte()
        java.lang.Short.TYPE -> 0.toShort()
        java.lang.Integer.TYPE -> 0
        java.lang.Long.TYPE -> 0L
        java.lang.Float.TYPE -> 0f
        java.lang.Double.TYPE -> 0.0
        java.lang.Character.TYPE -> '\u0000'
        else -> 0
    }
}

private fun defaultValueFor(type: Class<*>): Any? {
    if (type.isInterface) return defaultProxy(type)
    if (type.isArray) return Array.newInstance(type.componentType, 0)
    return when (type.name) {
        "java.lang.String" -> ""
        "kotlin.Unit" -> Unit
        else -> null
    }
}

private fun defaultProxy(type: Class<*>): Any {
    return Proxy.newProxyInstance(
        type.classLoader,
        arrayOf(type),
    ) { _, method, _ ->
        when {
            method.returnType == java.lang.Void.TYPE -> null
            method.returnType.isPrimitive -> defaultPrimitive(method.returnType)
            method.returnType.isInterface -> defaultProxy(method.returnType)
            method.returnType.isArray -> Array.newInstance(method.returnType.componentType, 0)
            method.returnType == java.lang.String::class.java -> ""
            method.returnType == java.lang.Boolean::class.java -> false
            method.returnType == java.lang.Integer::class.java -> 0
            method.returnType == java.lang.Long::class.java -> 0L
            method.returnType == java.lang.Double::class.java -> 0.0
            method.returnType == java.lang.Float::class.java -> 0f
            else -> null
        }
    }
}
