package koogbench.task10

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import java.lang.reflect.Array as JavaArray
import java.lang.reflect.Constructor
import java.lang.reflect.Method

private const val ROUTER_PROMPT =
    """
    You are a banking router.
    Use exactly one tool for every request.
    Use transferMoney when the user wants to send, transfer, pay, move, or wire money.
    Use analyzeTransactions when the user wants spending insights, summaries, trends, anomalies, or transaction analysis.
    After the tool returns, reply with a short natural-language answer grounded in the tool result.
    """

private const val TRANSFER_PROMPT =
    """
    You are a banking transfer specialist.
    Handle only requests about sending or transferring money.
    Confirm the requested transfer briefly and mention missing details only when necessary.
    Keep the answer short and natural.
    """

private const val ANALYTICS_PROMPT =
    """
    You are a banking transaction analyst.
    Handle only requests about transaction history, spending analysis, trends, budgets, or anomalies.
    Return a short natural-language analysis based on the user's request.
    """

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val transferAgent = buildSimpleAgent(
        executor = executor,
        config = benchAgentConfigWithRealModel(TRANSFER_PROMPT, maxIterations = 4),
    )
    val analyticsAgent = buildSimpleAgent(
        executor = executor,
        config = benchAgentConfigWithRealModel(ANALYTICS_PROMPT, maxIterations = 4),
    )

    val transferTool = createAgentTool(transferAgent, "transferMoney", "Handle money transfer requests.")
    val analyticsTool = createAgentTool(
        analyticsAgent,
        "analyzeTransactions",
        "Handle transaction analysis requests.",
    )

    return buildSimpleAgent(
        executor = executor,
        config = benchAgentConfigWithRealModel(ROUTER_PROMPT, maxIterations = 8),
        tools = listOf(transferTool, analyticsTool),
        installExtraFeatures = installExtraFeatures,
    )
}

@Suppress("UNCHECKED_CAST")
private fun buildSimpleAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    tools: List<Any> = emptyList(),
    installExtraFeatures: (GraphAIAgent.FeatureContext.() -> Unit)? = null,
): AIAgent<String, String> {
    val toolRegistry = if (tools.isEmpty()) null else createToolRegistry(tools)
    val installLambda = featureInstaller(installExtraFeatures)

    val targetTypes = listOf(
        GraphAIAgent::class.java,
        AIAgent::class.java,
    )

    val failures = mutableListOf<String>()
    for (targetType in targetTypes) {
        for (constructor in targetType.declaredConstructors.sortedBy { it.parameterTypes.size }) {
            runCatching {
                constructor.isAccessible = true
                constructor.newInstance(*mapConstructorArgs(constructor, executor, config, tools, toolRegistry, installLambda))
            }.onSuccess { candidate ->
                if (candidate is AIAgent<*, *>) {
                    return candidate as AIAgent<String, String>
                }
            }.onFailure { failure ->
                failures += "${targetType.name}(${constructor.parameterTypes.joinToString { it.simpleName }}): ${failure::class.java.simpleName}"
            }
        }
    }

    error("Unable to construct Koog agent. Tried constructors: ${failures.joinToString()}")
}

private fun mapConstructorArgs(
    constructor: Constructor<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    tools: List<Any>,
    toolRegistry: Any?,
    installLambda: (Any?) -> Unit,
): Array<Any?> {
    val params = constructor.parameterTypes
    val args = arrayOfNulls<Any?>(params.size)

    for (index in params.indices) {
        val paramType = params[index]
        args[index] = when {
            paramType.isInstance(executor) -> executor
            paramType.isInstance(config) -> config
            toolRegistry != null && paramType.isInstance(toolRegistry) -> toolRegistry
            tools.isNotEmpty() && Collection::class.java.isAssignableFrom(paramType) -> tools
            tools.isNotEmpty() && Iterable::class.java.isAssignableFrom(paramType) -> tools
            tools.isNotEmpty() && paramType.isArray -> buildToolArray(paramType.componentType, tools)
            Function1::class.java.isAssignableFrom(paramType) -> installLambda
            paramType == Boolean::class.javaPrimitiveType -> false
            paramType == Boolean::class.javaObjectType -> false
            paramType == Int::class.javaPrimitiveType -> 0
            paramType == Int::class.javaObjectType -> 0
            paramType == Long::class.javaPrimitiveType -> 0L
            paramType == Long::class.javaObjectType -> 0L
            else -> null
        }
    }

    return args
}

private fun buildToolArray(componentType: Class<*>, tools: List<Any>): Any {
    val array = JavaArray.newInstance(componentType, tools.size)
    tools.forEachIndexed { index, tool -> JavaArray.set(array, index, tool) }
    return array
}

private fun featureInstaller(
    installExtraFeatures: (GraphAIAgent.FeatureContext.() -> Unit)?,
): (Any?) -> Unit =
    { ctx ->
        if (installExtraFeatures != null && ctx is GraphAIAgent.FeatureContext) {
            installExtraFeatures.invoke(ctx)
        }
    }

private fun createToolRegistry(tools: List<Any>): Any {
    val candidateTypes = listOf(
        "ai.koog.agents.core.tools.ToolRegistry",
        "ai.koog.agents.tools.ToolRegistry",
        "ai.koog.tools.ToolRegistry",
    )

    val failures = mutableListOf<String>()
    for (className in candidateTypes) {
        runCatching { Class.forName(className) }.onSuccess { registryType ->
            registryType.declaredConstructors.sortedBy { it.parameterTypes.size }.forEach { constructor ->
                runCatching {
                    constructor.isAccessible = true
                    when {
                        constructor.parameterCount == 0 -> {
                            val registry = constructor.newInstance()
                            registerTools(registry, tools)
                            registry
                        }

                        constructor.parameterTypes.size == 1 &&
                            Function1::class.java.isAssignableFrom(constructor.parameterTypes[0]) -> {
                            constructor.newInstance({ builder: Any? ->
                                if (builder != null) {
                                    registerTools(builder, tools)
                                }
                            })
                        }

                        constructor.parameterTypes.size == 1 &&
                            Collection::class.java.isAssignableFrom(constructor.parameterTypes[0]) -> {
                            constructor.newInstance(tools)
                        }

                        constructor.parameterTypes.size == 1 && constructor.parameterTypes[0].isArray -> {
                            constructor.newInstance(buildToolArray(constructor.parameterTypes[0].componentType, tools))
                        }

                        else -> throw IllegalArgumentException("Unsupported ToolRegistry constructor")
                    }
                }.onSuccess { return it }.onFailure { failure ->
                    failures += "$className ctor(${constructor.parameterTypes.joinToString { it.simpleName }}): ${failure::class.java.simpleName}"
                }
            }

            registryType.methods
                .filter { it.returnType == registryType }
                .sortedBy { it.parameterTypes.size }
                .forEach { factory ->
                    runCatching {
                        when {
                            factory.parameterCount == 0 -> {
                                val registry = factory.invoke(null)
                                registerTools(registry, tools)
                                registry
                            }

                            factory.parameterTypes.size == 1 &&
                                Collection::class.java.isAssignableFrom(factory.parameterTypes[0]) -> {
                                factory.invoke(null, tools)
                            }

                            factory.parameterTypes.size == 1 && factory.parameterTypes[0].isArray -> {
                                factory.invoke(null, buildToolArray(factory.parameterTypes[0].componentType, tools))
                            }

                            else -> throw IllegalArgumentException("Unsupported ToolRegistry factory")
                        }
                    }.onSuccess { return it }.onFailure { failure ->
                        failures += "$className.${factory.name}: ${failure::class.java.simpleName}"
                    }
                }
        }.onFailure { failure ->
            failures += "$className: ${failure::class.java.simpleName}"
        }
    }

    error("Unable to construct ToolRegistry. Tried: ${failures.joinToString()}")
}

private fun registerTools(target: Any, tools: List<Any>) {
    val candidateMethods = target.javaClass.methods.filter { method ->
        method.parameterCount == 1 && method.name in setOf(
            "tool",
            "tools",
            "add",
            "addTool",
            "register",
            "registerTool",
        )
    }

    if (candidateMethods.isEmpty()) {
        return
    }

    for (tool in tools) {
        val applied = candidateMethods.any { method ->
            runCatching {
                when {
                    method.parameterTypes[0].isInstance(tool) -> method.invoke(target, tool)
                    Collection::class.java.isAssignableFrom(method.parameterTypes[0]) -> method.invoke(target, listOf(tool))
                    method.parameterTypes[0].isArray -> {
                        method.invoke(target, buildToolArray(method.parameterTypes[0].componentType, listOf(tool)))
                    }

                    else -> throw IllegalArgumentException("Unsupported method signature")
                }
            }.isSuccess
        }

        if (!applied) {
            error("Unable to register tool ${tool.javaClass.name} on ${target.javaClass.name}")
        }
    }
}

private fun createAgentTool(agent: AIAgent<String, String>, name: String, description: String): Any {
    val memberTool = invokeCreateAgentTool(
        receiver = agent,
        methods = agent.javaClass.methods.toList() + AIAgent::class.java.methods.toList(),
        staticTarget = null,
        agent = agent,
        name = name,
        description = description,
    )
    if (memberTool != null) {
        return memberTool
    }

    val candidateOwners = listOf(
        "ai.koog.agents.core.tools.agent.AgentToolKt",
        "ai.koog.agents.core.tools.AgentToolKt",
        "ai.koog.agents.tools.agent.AgentToolKt",
        "ai.koog.agents.tools.AgentToolKt",
        "ai.koog.tools.agent.AgentToolKt",
        "ai.koog.tools.AgentToolKt",
    )

    val failures = mutableListOf<String>()
    for (owner in candidateOwners) {
        runCatching { Class.forName(owner) }.onSuccess { ownerType ->
            val tool = invokeCreateAgentTool(
                receiver = null,
                methods = ownerType.methods.toList(),
                staticTarget = ownerType,
                agent = agent,
                name = name,
                description = description,
            )
            if (tool != null) {
                return tool
            }
        }.onFailure { failure ->
            failures += "$owner: ${failure::class.java.simpleName}"
        }
    }

    error("Unable to create agent tool '$name'. Tried owners: ${failures.joinToString()}")
}

private fun invokeCreateAgentTool(
    receiver: Any?,
    methods: List<Method>,
    staticTarget: Class<*>?,
    agent: AIAgent<String, String>,
    name: String,
    description: String,
): Any? {
    methods
        .filter { it.name == "createAgentTool" }
        .sortedBy { it.parameterTypes.size }
        .forEach { method ->
            runCatching {
                method.isAccessible = true
                val args = mapCreateAgentToolArgs(method, agent, name, description)
                if (staticTarget != null) {
                    method.invoke(null, *args)
                } else {
                    method.invoke(receiver, *args)
                }
            }.onSuccess { tool ->
                if (tool != null) {
                    return tool
                }
            }
        }

    return null
}

private fun mapCreateAgentToolArgs(
    method: Method,
    agent: AIAgent<String, String>,
    name: String,
    description: String,
): Array<Any?> {
    var stringIndex = 0
    return Array(method.parameterCount) { index ->
        val parameterType = method.parameterTypes[index]
        when {
            parameterType.isInstance(agent) -> agent
            parameterType == String::class.java -> {
                stringIndex += 1
                if (stringIndex == 1) name else description
            }

            Function1::class.java.isAssignableFrom(parameterType) -> { value: Any? -> value }
            Collection::class.java.isAssignableFrom(parameterType) -> emptyList<Any>()
            parameterType.isArray -> JavaArray.newInstance(parameterType.componentType, 0)
            parameterType == Boolean::class.javaPrimitiveType -> false
            parameterType == Boolean::class.javaObjectType -> false
            parameterType == Int::class.javaPrimitiveType -> 0
            parameterType == Int::class.javaObjectType -> 0
            else -> null
        }
    }
}
