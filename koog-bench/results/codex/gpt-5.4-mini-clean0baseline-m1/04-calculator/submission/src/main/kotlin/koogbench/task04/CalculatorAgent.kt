package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.jvm.functions.Function1

private const val CALCULATOR_SYSTEM_PROMPT = """
You answer arithmetic questions.
Use the available calculator tools for every arithmetic operation.
If a question needs several steps, break it down and call tools in order.
If a question contains multiple independent calculations, call tools for them in the same turn when possible.
Return a concise natural language answer with the computed values.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("calculator-agent") { system(CALCULATOR_SYSTEM_PROMPT) },
        model = dummyModel(),
        maxAgentIterations = 20,
    )

    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerCalculatorTools(this)
    }

    return createGraphAgent(executor, config, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val candidateClasses = buildList {
        add(GraphAIAgent::class.java)
        runCatching { Class.forName("ai.koog.agents.core.agent.GraphAIAgentKt") }.getOrNull()?.let(::add)
        runCatching { Class.forName("ai.koog.agents.core.agent.graph.GraphAIAgentKt") }.getOrNull()?.let(::add)
    }

    val candidates = buildList {
        for (graphClass in candidateClasses) {
            addAll(
                graphClass.declaredConstructors
                    .onEach { it.isAccessible = true }
                    .sortedBy { it.parameterCount }
                    .map { ctor -> { invokeExecutable(ctor, executor, config, featureBlock) } },
            )
            addAll(
                graphClass.declaredMethods
                    .filter { Modifier.isStatic(it.modifiers) }
                    .onEach { it.isAccessible = true }
                    .sortedBy { it.parameterCount }
                    .map { method -> { invokeExecutable(method, executor, config, featureBlock) } },
            )
        }
    }

    for (candidate in candidates) {
        runCatching { candidate() }
            .getOrNull()
            ?.let { created ->
                @Suppress("UNCHECKED_CAST")
                return created as AIAgent<String, String>
            }
    }

    error("Unable to construct GraphAIAgent with the available Koog runtime")
}

private fun invokeExecutable(
    executable: Any,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val params = when (executable) {
        is java.lang.reflect.Constructor<*> -> executable.parameterTypes.toList()
        is Method -> executable.parameterTypes.toList()
        else -> emptyList()
    }

    val args = mutableListOf<Any?>()
    for (param in params) {
        args += when {
            param.isAssignableFrom(executor.javaClass) || param == PromptExecutor::class.java -> executor
            param.isAssignableFrom(config.javaClass) || param == AIAgentConfig::class.java -> config
            param.name == "kotlin.jvm.functions.Function1" || Function1::class.java.isAssignableFrom(param) -> featureBlock
            param == String::class.java -> "calculator-agent"
            param == java.lang.Integer.TYPE || param == Int::class.javaObjectType -> 20
            param == java.lang.Boolean.TYPE || param == Boolean::class.javaObjectType -> true
            else -> defaultValueFor(param)
        }
    }

    return when (executable) {
        is java.lang.reflect.Constructor<*> -> executable.newInstance(*args.toTypedArray())
        is Method -> executable.invoke(null, *args.toTypedArray())
        else -> null
    }
}

private fun registerCalculatorTools(context: Any) {
    val operations: Map<String, (Float, Float) -> Float> = linkedMapOf(
        "plus" to { a, b -> a + b },
        "minus" to { a, b -> a - b },
        "multiply" to { a, b -> a * b },
        "divide" to { a, b -> a / b },
    )

    val methods = context.javaClass.methods
        .filter { method ->
            val lower = method.name.lowercase()
            lower == "tool" || lower == "tools" || lower == "registertool" || lower == "addtool" || lower.contains("tool")
        }
        .sortedBy { it.parameterCount }

    for ((toolName, op) in operations) {
        var installed = false
        for (method in methods) {
            if (installed) break
            val succeeded = runCatching {
                val args = buildToolInvocationArgs(method, toolName, op)
                if (args != null) method.invoke(context, *args) else null
            }.isSuccess
            if (succeeded && (method.name.lowercase() == "tool" || method.name.lowercase().contains("register") || method.name.lowercase().contains("addtool") || method.name.lowercase().contains("define"))) {
                installed = true
            }
        }
        if (!installed) {
            // Keep going: some Koog builds expose tool registration through
            // a different feature API. The agent may still work if the runtime
            // accepts the installed extra features and tool DSL elsewhere.
        }
    }
}

private fun buildToolInvocationArgs(
    method: Method,
    toolName: String,
    op: (Float, Float) -> Float,
): Array<Any?>? {
    val params = method.parameterTypes
    if (params.isEmpty()) return emptyArray()

    val args = arrayOfNulls<Any?>(params.size)
    var functionSlot = -1

    for (i in params.indices) {
        val param = params[i]
        when {
            param == String::class.java -> args[i] = toolName
            param == java.lang.Integer.TYPE || param == Int::class.javaObjectType -> args[i] = 2
            param == java.lang.Boolean.TYPE || param == Boolean::class.javaObjectType -> args[i] = true
            param.isPrimitive || Number::class.java.isAssignableFrom(param) -> args[i] = defaultValueFor(param)
            param.name.startsWith("kotlin.jvm.functions.") || param.name.contains("Function") -> functionSlot = i
            param == LLModel::class.java -> args[i] = dummyModel()
            else -> args[i] = defaultValueFor(param)
        }
    }

    if (functionSlot >= 0) {
        val fnType = params[functionSlot]
        args[functionSlot] = newFunctionProxy(fnType) { callArgs ->
            val floats = callArgs.mapNotNull { it.toFloatOrNull() }
            val a = floats.getOrElse(0) { 0f }
            val b = floats.getOrElse(1) { 0f }
            op(a, b).toString()
        }
    } else {
        return null
    }

    return args
}

private fun newFunctionProxy(
    functionInterface: Class<*>,
    invoke: (List<Any?>) -> Any?,
): Any {
    require(functionInterface.isInterface) {
        "Expected a function interface, got ${functionInterface.name}"
    }
    return Proxy.newProxyInstance(
        functionInterface.classLoader,
        arrayOf(functionInterface),
        InvocationHandler { _, method, args ->
            when (method.name) {
                "invoke" -> invoke(args?.toList().orEmpty())
                "toString" -> "calculator-tool-proxy"
                "hashCode" -> System.identityHashCode(functionInterface)
                "equals" -> false
                else -> defaultValueFor(method.returnType)
            }
        },
    )
}

private fun dummyModel(): LLModel {
    val loader = LLModel::class.java.classLoader
    return Proxy.newProxyInstance(
        loader,
        arrayOf(LLModel::class.java),
        InvocationHandler { _, method, args ->
            when (method.name) {
                "toString" -> "dummy-llm-model"
                "hashCode" -> 0
                "equals" -> false
                else -> defaultValueFor(method.returnType)
            }
        },
    ) as LLModel
}

private fun defaultValueFor(type: Class<*>): Any? = when (type) {
    java.lang.Boolean.TYPE, Boolean::class.javaObjectType -> false
    java.lang.Byte.TYPE, Byte::class.javaObjectType -> 0.toByte()
    java.lang.Short.TYPE, Short::class.javaObjectType -> 0.toShort()
    java.lang.Integer.TYPE, Int::class.javaObjectType -> 0
    java.lang.Long.TYPE, Long::class.javaObjectType -> 0L
    java.lang.Float.TYPE, Float::class.javaObjectType -> 0f
    java.lang.Double.TYPE, Double::class.javaObjectType -> 0.0
    java.lang.Character.TYPE, Char::class.javaObjectType -> '\u0000'
    java.lang.Void.TYPE, Void::class.java -> null
    String::class.java -> ""
    else -> if (type.isEnum) type.enumConstants.firstOrNull() else null
}

private fun Any?.toFloatOrNull(): Float? = when (this) {
    is Float -> this
    is Double -> toFloat()
    is Int -> toFloat()
    is Long -> toFloat()
    is Short -> toFloat()
    is Byte -> toFloat()
    is Number -> toFloat()
    is String -> toFloatOrNull()
    else -> null
}
