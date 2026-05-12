package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val transferAgent = buildSpecializedAgent(
        executor = executor,
        agentName = "transfer-agent",
        systemPrompt = """
            You handle banking money transfer requests.
            Read the user's request and respond with a short natural language message.
            Confirm the intended transfer details when they are present.
            If a detail is missing, mention what is missing briefly.
            Do not analyze spending patterns or categorize transactions.
        """.trimIndent(),
    )

    val analyticsAgent = buildSpecializedAgent(
        executor = executor,
        agentName = "analytics-agent",
        systemPrompt = """
            You handle banking transaction analysis requests.
            Read the user's request and respond with a short natural language answer.
            Summarize spending, trends, unusual activity, or transaction categories when asked.
            Do not perform money transfers.
        """.trimIndent(),
    )

    val transferTool = createAgentToolReflectively(
        agent = transferAgent,
        toolName = "transferMoney",
        description = "Handles requests to send or transfer money.",
    )
    val analyticsTool = createAgentToolReflectively(
        agent = analyticsAgent,
        toolName = "analyzeTransactions",
        description = "Handles requests to analyze, summarize, or inspect transactions.",
    )

    val routerPrompt = """
        You are a banking router.
        Always choose exactly one tool for every user request.
        Use transferMoney for requests about sending, wiring, paying, transferring, or moving money.
        Use analyzeTransactions for requests about transactions, spending, categories, trends, summaries, or anomalies.
        After the tool returns, reply with a short natural language answer based on the tool result.
        Never answer without calling one of the two tools first.
    """.trimIndent()

    return buildGraphAgent(
        executor = executor,
        agentName = "bank-router",
        systemPrompt = routerPrompt,
        tools = listOf(transferTool, analyticsTool),
        featureBlock = {
            registerToolReflectively(transferTool)
            registerToolReflectively(analyticsTool)
            installExtraFeatures()
        },
    )
}

private fun buildSpecializedAgent(
    executor: PromptExecutor,
    agentName: String,
    systemPrompt: String,
): AIAgent<String, String> {
    return buildGraphAgent(
        executor = executor,
        agentName = agentName,
        systemPrompt = systemPrompt,
        tools = emptyList(),
        featureBlock = {},
    )
}

private fun buildGraphAgent(
    executor: PromptExecutor,
    agentName: String,
    systemPrompt: String,
    tools: List<Any>,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt(agentName) { system(systemPrompt) },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )
    val spec = AgentSpec(
        executor = executor,
        config = config,
        name = agentName,
        tools = tools,
        featureBlock = featureBlock,
    )

    val directFactory = buildAgentViaFactories(spec)
    if (directFactory != null) {
        @Suppress("UNCHECKED_CAST")
        return directFactory as AIAgent<String, String>
    }

    error("Unable to construct Koog GraphAIAgent with the available reflective factories.")
}

private data class AgentSpec(
    val executor: PromptExecutor,
    val config: AIAgentConfig,
    val name: String,
    val tools: List<Any>,
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
)

private fun buildAgentViaFactories(spec: AgentSpec): AIAgent<*, *>? {
    val constructorTargets = listOf(GraphAIAgent::class.java, AIAgent::class.java)
    for (target in constructorTargets) {
        for (constructor in target.declaredConstructors.sortedBy { it.parameterCount }) {
            if (constructor.isSynthetic) continue
            val args = mapParameters(constructor.parameterTypes.toList(), spec) ?: continue
            runCatching {
                constructor.isAccessible = true
                constructor.newInstance(*args)
            }.getOrNull()?.let { if (it is AIAgent<*, *>) return it }
        }
    }

    val methodTargets = buildList {
        add(GraphAIAgent::class.java to null)
        add(AIAgent::class.java to null)
        companionTarget(GraphAIAgent::class.java)?.let { add(it.javaClass to it) }
        companionTarget(AIAgent::class.java)?.let { add(it.javaClass to it) }
    }

    for ((ownerClass, receiver) in methodTargets) {
        val methods = ownerClass.declaredMethods
            .filter { method ->
                method.returnType != Void.TYPE &&
                    AIAgent::class.java.isAssignableFrom(method.returnType) &&
                    method.name.lowercase() in setOf("create", "build", "invoke", "agent")
            }
            .sortedBy { it.parameterCount }

        for (method in methods) {
            val args = mapParameters(method.parameterTypes.toList(), spec) ?: continue
            runCatching {
                method.isAccessible = true
                method.invoke(receiver, *args)
            }.getOrNull()?.let { if (it is AIAgent<*, *>) return it }
        }
    }

    return null
}

private fun companionTarget(owner: Class<*>): Any? {
    return runCatching {
        owner.declaredFields.firstOrNull { field ->
            Modifier.isStatic(field.modifiers) && field.name == "Companion"
        }?.let { field ->
            field.isAccessible = true
            field.get(null)
        }
    }.getOrNull()
}

private fun mapParameters(
    parameterTypes: List<Class<*>>,
    spec: AgentSpec,
): Array<Any?>? {
    val args = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        val value = mapSingleParameter(parameterType, spec) ?: return null
        args += value
    }
    return args.toTypedArray()
}

private fun mapSingleParameter(parameterType: Class<*>, spec: AgentSpec): Any? {
    return when {
        PromptExecutor::class.java.isAssignableFrom(parameterType) -> spec.executor
        AIAgentConfig::class.java.isAssignableFrom(parameterType) -> spec.config
        parameterType.name == "kotlin.jvm.functions.Function1" -> spec.featureBlock
        parameterType == String::class.java -> spec.name
        parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 8
        parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
        Iterable::class.java.isAssignableFrom(parameterType) || Collection::class.java.isAssignableFrom(parameterType) -> spec.tools
        parameterType.isArray -> java.lang.reflect.Array.newInstance(
            parameterType.componentType,
            spec.tools.size,
        ).also { array ->
            spec.tools.forEachIndexed { index, tool ->
                if (!parameterType.componentType.isAssignableFrom(tool.javaClass) &&
                    parameterType.componentType != Any::class.java
                ) {
                    return null
                }
                java.lang.reflect.Array.set(array, index, tool)
            }
        }
        parameterType.name.contains("Strategy", ignoreCase = true) -> createStrategyReflectively(parameterType, spec)
        else -> null
    }
}

private fun createStrategyReflectively(strategyType: Class<*>, spec: AgentSpec): Any? {
    val constructors = strategyType.declaredConstructors
        .filterNot(Constructor<*>::isSynthetic)
        .sortedBy { it.parameterCount }
    for (constructor in constructors) {
        val args = ArrayList<Any?>()
        var supported = true
        for (parameterType in constructor.parameterTypes) {
            val arg = when {
                Iterable::class.java.isAssignableFrom(parameterType) ||
                    Collection::class.java.isAssignableFrom(parameterType) -> spec.tools
                parameterType.isArray -> java.lang.reflect.Array.newInstance(
                    parameterType.componentType,
                    spec.tools.size,
                ).also { array ->
                    spec.tools.forEachIndexed { index, tool ->
                        if (!parameterType.componentType.isAssignableFrom(tool.javaClass) &&
                            parameterType.componentType != Any::class.java
                        ) {
                            supported = false
                            return@also
                        }
                        java.lang.reflect.Array.set(array, index, tool)
                    }
                }
                parameterType == String::class.java -> spec.name
                parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 8
                parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
                else -> null
            }
            if (!supported || arg == null) {
                supported = false
                break
            }
            args += arg
        }
        if (!supported) continue
        runCatching {
            constructor.isAccessible = true
            constructor.newInstance(*args.toTypedArray())
        }.getOrNull()?.let { return it }
    }
    return null
}

private fun createAgentToolReflectively(
    agent: AIAgent<String, String>,
    toolName: String,
    description: String,
): Any {
    val agentMethods = (agent.javaClass.methods + AIAgent::class.java.methods)
        .filter { method ->
            method.returnType != Void.TYPE &&
                method.name.lowercase() in setOf("createagenttool", "createtool", "astool", "totool")
        }

    for (method in agentMethods) {
        invokeToolFactory(method, receiver = agent, agent = agent, toolName = toolName, description = description)
            ?.let { return it }
    }

    val utilityClasses = listOf(
        "ai.koog.agents.core.tools.AgentToolKt",
        "ai.koog.agents.core.tools.AgentToolsKt",
        "ai.koog.agents.core.tools.agent.AgentToolKt",
        "ai.koog.agents.core.tools.agent.AgentToolsKt",
        "ai.koog.agents.tools.AgentToolKt",
        "ai.koog.agents.tools.AgentToolsKt",
        "ai.koog.agents.tools.agent.AgentToolKt",
        "ai.koog.agents.tools.agent.AgentToolsKt",
        "ai.koog.agents.ext.tools.AgentToolKt",
        "ai.koog.agents.ext.tools.AgentToolsKt",
        "ai.koog.agents.ext.tools.agent.AgentToolKt",
        "ai.koog.agents.ext.tools.agent.AgentToolsKt",
    )

    for (className in utilityClasses) {
        val clazz = runCatching { Class.forName(className) }.getOrNull() ?: continue
        val methods = clazz.declaredMethods.filter { method ->
            Modifier.isStatic(method.modifiers) &&
                method.returnType != Void.TYPE &&
                method.name.lowercase() in setOf("createagenttool", "createtool", "agenttool", "astool", "totool")
        }
        for (method in methods) {
            invokeToolFactory(method, receiver = null, agent = agent, toolName = toolName, description = description)
                ?.let { return it }
        }
    }

    error("Unable to create agent-tool '$toolName' reflectively.")
}

private fun invokeToolFactory(
    method: Method,
    receiver: Any?,
    agent: AIAgent<String, String>,
    toolName: String,
    description: String,
): Any? {
    val args = ArrayList<Any?>()
    for (parameterType in method.parameterTypes) {
        val arg = when {
            AIAgent::class.java.isAssignableFrom(parameterType) -> agent
            parameterType == String::class.java && args.none { it == toolName } -> toolName
            parameterType == String::class.java -> description
            else -> return null
        }
        args += arg
    }
    return runCatching {
        method.isAccessible = true
        method.invoke(receiver, *args.toTypedArray())
    }.getOrNull()
}

private fun GraphAIAgent.FeatureContext.registerToolReflectively(tool: Any) {
    val methods = this::class.java.methods.sortedWith(
        compareBy<Method> { !it.name.lowercase().contains("tool") }.thenBy { it.parameterCount },
    )

    for (method in methods) {
        val name = method.name.lowercase()
        if (!name.contains("tool") && !name.contains("register")) continue

        var invoked = false
        val result = runCatching {
            method.isAccessible = true
            when {
                method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(tool.javaClass) -> {
                    invoked = true
                    method.invoke(this, tool)
                }
                method.parameterCount == 1 && method.parameterTypes[0].isArray &&
                    method.parameterTypes[0].componentType.isAssignableFrom(tool.javaClass) -> {
                    invoked = true
                    method.invoke(this, arrayOf(tool))
                }
                method.parameterCount == 1 &&
                    (Iterable::class.java.isAssignableFrom(method.parameterTypes[0]) ||
                        Collection::class.java.isAssignableFrom(method.parameterTypes[0])) -> {
                    invoked = true
                    method.invoke(this, listOf(tool))
                }
                else -> return@runCatching null
            }
        }.getOrNull()

        if (invoked && (result != null || method.returnType == Void.TYPE)) {
            return
        }
    }

    error("Unable to register tool '${tool.javaClass.name}' on Koog feature context.")
}
