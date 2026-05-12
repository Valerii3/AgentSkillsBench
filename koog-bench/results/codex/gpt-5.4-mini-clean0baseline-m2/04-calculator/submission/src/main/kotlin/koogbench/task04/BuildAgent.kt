package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Array
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.jvm.functions.Function1
import kotlin.jvm.functions.Function2
import kotlin.jvm.functions.Function3

private const val CALCULATOR_PROMPT = """
You are a calculator agent.

You must solve arithmetic questions by using the available tools rather than
doing the arithmetic directly in the final response.

Rules:
- Use the arithmetic tools for all numeric work.
- If the user asks for multiple independent calculations, you may call tools in
  parallel when possible.
- If the user asks for a multi-step calculation, chain tool calls sequentially.
- Return a concise natural-language answer that states the result.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installCalculatorTools()
        installExtraFeatures()
    }

    return createGraphAgent(executor, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agentClass = GraphAIAgent::class.java
    val promptValue = prompt("calculator-agent") {
        system(CALCULATOR_PROMPT)
    }

    // Try public constructors first.
    for (ctor in agentClass.constructors) {
        val args = buildArguments(ctor, executor, promptValue, featureBlock) ?: continue
        val instance = instantiate(ctor, args)
        if (instance is AIAgent<*, *>) {
            if (args.none { it === featureBlock }) {
                maybeInstallFeatures(instance, featureBlock)
            }
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }

    // Then try common static factory methods.
    for (method in agentClass.methods) {
        if (!Modifier.isStatic(method.modifiers)) continue
        if (method.name !in setOf("create", "build", "invoke", "fromExecutor")) continue
        val args = buildArguments(method, executor, promptValue, featureBlock) ?: continue
        val instance = instantiate(method, args)
        if (instance is AIAgent<*, *>) {
            if (args.none { it === featureBlock }) {
                maybeInstallFeatures(instance, featureBlock)
            }
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        }
    }

    error("Unable to construct GraphAIAgent using the available Koog API surface.")
}

private fun buildArguments(
    executable: Constructor<*>,
    executor: PromptExecutor,
    promptValue: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): List<Any?>? = executable.parameterTypes.map { parameterType ->
    adaptArgument(parameterType, executor, promptValue, featureBlock)
}

private fun buildArguments(
    executable: Method,
    executor: PromptExecutor,
    promptValue: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): List<Any?>? = executable.parameterTypes.map { parameterType ->
    adaptArgument(parameterType, executor, promptValue, featureBlock)
}

private fun adaptArgument(
    parameterType: Class<*>,
    executor: PromptExecutor,
    promptValue: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    if (parameterType.isInstance(executor)) return executor
    if (parameterType.isAssignableFrom(executor.javaClass)) return executor

    val typeName = parameterType.name
    val simpleName = parameterType.simpleName

    if (typeName.contains("PromptExecutor")) return executor
    if (typeName.endsWith(".Prompt") || simpleName == "Prompt" || simpleName.contains("Prompt")) return promptValue
    if (typeName.contains("FeatureContext") || simpleName.contains("FeatureContext")) return featureBlock
    if (typeName.contains("Function1") || Function1::class.java.isAssignableFrom(parameterType)) return featureBlock
    if (typeName.contains("Function2") || Function2::class.java.isAssignableFrom(parameterType)) {
        return { a: Float, b: Float -> (a + b).toString() }
    }
    if (typeName.contains("Function3") || Function3::class.java.isAssignableFrom(parameterType)) {
        return { a: Float, b: Float, _: Any? -> (a + b).toString() }
    }
    if (parameterType == String::class.java) return "calculator-agent"
    if (parameterType == java.lang.String::class.java) return "calculator-agent"
    if (parameterType == Int::class.java || parameterType == Integer::class.java) return 20
    if (parameterType == Long::class.java || parameterType == java.lang.Long::class.java) return 20L
    if (parameterType == Boolean::class.java || parameterType == java.lang.Boolean::class.java) return true
    if (parameterType == Float::class.java || parameterType == java.lang.Float::class.java) return 0f
    if (parameterType == Double::class.java || parameterType == java.lang.Double::class.java) return 0.0
    if (parameterType.isEnum) return parameterType.enumConstants.firstOrNull()
    if (parameterType.isInterface) return newDefaultProxy(parameterType)
    if (parameterType.isArray) return Array.newInstance(parameterType.componentType, 0)

    if (simpleName.contains("Config") || simpleName.contains("Settings")) {
        return instantiateBestEffort(parameterType, executor, promptValue, featureBlock)
    }

    return null
}

private fun instantiateBestEffort(
    type: Class<*>,
    executor: PromptExecutor,
    promptValue: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    for (ctor in type.constructors) {
        val args = mutableListOf<Any?>()
        var compatible = true
        for (parameterType in ctor.parameterTypes) {
            val value = adaptArgument(parameterType, executor, promptValue, featureBlock)
            if (value == null && parameterType.isPrimitive) {
                compatible = false
                break
            }
            args += value
        }
        if (!compatible) continue
        runCatching { return ctor.newInstance(*args.toTypedArray()) }.getOrNull()
    }
    return if (type.isInterface) newDefaultProxy(type) else null
}

private fun newDefaultProxy(type: Class<*>): Any {
    val handler = java.lang.reflect.InvocationHandler { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
            java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
            java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
            java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
            java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
            java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
            java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
            java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
            java.lang.Void.TYPE -> null
            String::class.java -> ""
            else -> defaultObjectFor(method.returnType)
        }
    }
    return Proxy.newProxyInstance(type.classLoader, arrayOf(type), handler)
}

private fun defaultObjectFor(type: Class<*>): Any? {
    if (type.isInterface) return newDefaultProxy(type)
    if (type.isArray) return Array.newInstance(type.componentType, 0)
    return when (type) {
        java.lang.Boolean::class.java, Boolean::class.javaPrimitiveType -> false
        java.lang.Byte::class.java, Byte::class.javaPrimitiveType -> 0.toByte()
        java.lang.Short::class.java, Short::class.javaPrimitiveType -> 0.toShort()
        java.lang.Integer::class.java, Int::class.javaPrimitiveType -> 0
        java.lang.Long::class.java, Long::class.javaPrimitiveType -> 0L
        java.lang.Float::class.java, Float::class.javaPrimitiveType -> 0f
        java.lang.Double::class.java, Double::class.javaPrimitiveType -> 0.0
        java.lang.Character::class.java, Char::class.javaPrimitiveType -> '\u0000'
        String::class.java -> ""
        else -> null
    }
}

private fun instantiate(executable: Constructor<*>, args: List<Any?>): Any =
    executable.newInstance(*args.toTypedArray())

private fun instantiate(executable: Method, args: List<Any?>): Any =
    executable.invoke(null, *args.toTypedArray())

private fun maybeInstallFeatures(
    target: Any,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
) {
    val methods = target.javaClass.methods
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("feature") || name.contains("install") || name.contains("configure") || name.contains("setup")
        }
        .sortedWith(compareBy({ it.parameterCount }, { it.name }))

    for (method in methods) {
        val args = when (method.parameterCount) {
            0 -> emptyList()
            1 -> {
                val parameterType = method.parameterTypes[0]
                when {
                    parameterType.name.contains("FeatureContext") || parameterType.name.contains("Function1") || Function1::class.java.isAssignableFrom(parameterType) -> listOf(featureBlock)
                    else -> null
                }
            }
            else -> null
        } ?: continue

        runCatching {
            method.isAccessible = true
            method.invoke(target, *args.toTypedArray())
        }.onSuccess { return }
    }
}

private fun GraphAIAgent.FeatureContext.installCalculatorTools() {
    registerCalculatorTool("plus") { a, b -> a + b }
    registerCalculatorTool("minus") { a, b -> a - b }
    registerCalculatorTool("multiply") { a, b -> a * b }
    registerCalculatorTool("divide") { a, b -> a / b }
}

private fun GraphAIAgent.FeatureContext.registerCalculatorTool(
    toolName: String,
    operation: (Float, Float) -> Float,
) {
    val context = this as Any
    val syncBinary: (Float, Float) -> String = { a, b -> operation(a, b).toString() }
    val suspendBinary: suspend (Float, Float) -> String = { a, b -> operation(a, b).toString() }

    val candidates = context.javaClass.methods
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("tool") || name.contains("register") || name.contains("define")
        }
        .sortedWith(compareBy({ it.parameterCount }, { it.name }))

    for (method in candidates) {
        val args = buildToolArguments(method, toolName, syncBinary, suspendBinary) ?: continue
        runCatching {
            method.isAccessible = true
            method.invoke(context, *args.toTypedArray())
        }.onSuccess { return }
    }
}

private fun buildToolArguments(
    method: Method,
    toolName: String,
    syncBinary: (Float, Float) -> String,
    suspendBinary: suspend (Float, Float) -> String,
): List<Any?>? {
    val parameterTypes = method.parameterTypes
    if (parameterTypes.isEmpty()) return null

    val args = mutableListOf<Any?>()
    var stringSlots = 0
    for (parameterType in parameterTypes) {
        if (parameterType == String::class.java || parameterType == java.lang.String::class.java) {
            stringSlots += 1
        }
    }

    for ((index, parameterType) in parameterTypes.withIndex()) {
        val value = when {
            parameterType == String::class.java || parameterType == java.lang.String::class.java -> {
                if (index == 0 || stringSlots == 1) toolName else "Returns the result of $toolName."
            }
            parameterType.name.contains("Function3") || Function3::class.java.isAssignableFrom(parameterType) -> suspendBinary
            parameterType.name.contains("Function2") || Function2::class.java.isAssignableFrom(parameterType) -> syncBinary
            parameterType.name.contains("Function1") || Function1::class.java.isAssignableFrom(parameterType) -> syncBinary
            parameterType == Int::class.java || parameterType == Integer::class.java -> 2
            parameterType == Long::class.java || parameterType == java.lang.Long::class.java -> 2L
            parameterType == Boolean::class.java || parameterType == java.lang.Boolean::class.java -> false
            parameterType.isEnum -> parameterType.enumConstants.firstOrNull()
            parameterType.isInterface -> newDefaultProxy(parameterType)
            else -> null
        }
        if (value == null && parameterType.isPrimitive) return null
        args += value
    }
    return args
}
