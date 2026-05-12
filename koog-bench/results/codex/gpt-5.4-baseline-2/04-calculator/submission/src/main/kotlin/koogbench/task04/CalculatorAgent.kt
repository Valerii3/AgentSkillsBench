package koogbench.task04

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationTargetException
import kotlin.jvm.functions.Function1

private const val SYSTEM_PROMPT = """
    You are a calculator assistant.

    Solve arithmetic questions by using the available tools instead of doing
    the math directly in the final response.

    Rules:
    - Use the appropriate calculator tool for every arithmetic operation.
    - If a question has multiple independent calculations, issue them together
      so they can run in parallel.
    - If a question has dependent calculations, perform them step by step.
    - Return a concise natural-language answer at the end.
""".trimIndent()

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task04-calculator") {
            system(SYSTEM_PROMPT)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 12,
    )

    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        registerCalculatorTools()
        installExtraFeatures()
    }

    return createGraphAgent(executor, config, featureInstaller)
}

fun plus(a: Float, b: Float): String = (a + b).toString()

fun minus(a: Float, b: Float): String = (a - b).toString()

fun multiply(a: Float, b: Float): String = (a * b).toString()

fun divide(a: Float, b: Float): String = (a / b).toString()

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphClass = GraphAIAgent::class.java
    val constructorAttempts = listOf(
        arrayOf(executor, config, featureInstaller),
        arrayOf(config, executor, featureInstaller),
        arrayOf(executor, config),
        arrayOf(config, executor),
        arrayOf(executor),
        arrayOf(config),
    )

    for (args in constructorAttempts) {
        instantiate(graphClass, args)?.let { instance ->
            applyPendingFeatures(instance, featureInstaller)
            return instance.asAgent()
        }
    }

    invokeFactory(graphClass, executor, config, featureInstaller)?.let { instance ->
        applyPendingFeatures(instance, featureInstaller)
        return instance.asAgent()
    }

    error("Unable to construct GraphAIAgent with the available runtime API")
}

private fun invokeFactory(
    graphClass: Class<*>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val candidates = listOf("create", "build", "invoke", "from")
    val factories = buildList {
        addAll(graphClass.methods.filter { it.name in candidates })
        graphClass.declaredMethods.filterTo(this) { it.name in candidates }
        runCatching { graphClass.getField("Companion").get(null) }.getOrNull()?.let { companion ->
            addAll(companion.javaClass.methods.filter { it.name in candidates })
        }
    }

    for (method in factories) {
        val result = invokeIfCompatible(method, null, executor, config, featureInstaller)
            ?: invokeIfCompatible(method, null, config, executor, featureInstaller)
            ?: invokeIfCompatible(method, null, executor, config)
            ?: invokeIfCompatible(method, null, config, executor)
        if (result != null) return result
    }

    return null
}

private fun applyPendingFeatures(
    instance: Any,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
) {
    if (instance !is GraphAIAgent) return

    val methods = instance.javaClass.methods.toList() + instance.javaClass.declaredMethods
    for (method in methods) {
        if (!method.name.contains("feature", ignoreCase = true) &&
            !method.name.contains("install", ignoreCase = true) &&
            !method.name.contains("configure", ignoreCase = true)
        ) {
            continue
        }
        val result = invokeIfCompatible(method, instance, featureInstaller)
        if (result != null) return
    }
}

private fun GraphAIAgent.FeatureContext.registerCalculatorTools() {
    val functions: List<Pair<String, Any>> = listOf(
        "plus" to ::plus,
        "minus" to ::minus,
        "multiply" to ::multiply,
        "divide" to ::divide,
    )

    registerToolsOn(this, functions)
}

private fun registerToolsOn(target: Any, functions: List<Pair<String, Any>>) {
    if (tryRegisterTools(target, functions)) return

    val nested = target.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 0 &&
            method.name.contains("tool", ignoreCase = true)
    }?.let { method -> runCatching { method.invoke(target) }.getOrNull() }

    if (nested != null && nested !== target) {
        tryRegisterTools(nested, functions)
    }
}

private fun tryRegisterTools(target: Any, functions: List<Pair<String, Any>>): Boolean {
    val methods = target.javaClass.methods.toList() + target.javaClass.declaredMethods
    for ((name, fn) in functions) {
        for (method in methods) {
            if (!method.name.contains("tool", ignoreCase = true) &&
                !method.name.contains("function", ignoreCase = true) &&
                !method.name.contains("register", ignoreCase = true) &&
                !method.name.contains("add", ignoreCase = true)
            ) {
                continue
            }

            if (invokeIfCompatible(method, target, fn)) return true
            if (invokeIfCompatible(method, target, name, fn)) return true
            if (invokeIfCompatible(method, target, fn, name)) return true
        }
    }

    return false
}

private fun invokeIfCompatible(
    method: java.lang.reflect.Method,
    receiver: Any?,
    vararg args: Any?,
): Any? {
    if (!areCompatible(method.parameterTypes, args)) return null

    return try {
        method.isAccessible = true
        method.invoke(receiver, *args)
    } catch (_: InvocationTargetException) {
        null
    } catch (_: IllegalAccessException) {
        null
    }
}

private fun instantiate(clazz: Class<*>, args: Array<Any?>): Any? {
    for (ctor in clazz.constructors) {
        if (!areCompatible(ctor.parameterTypes, args)) continue
        return try {
            ctor.isAccessible = true
            ctor.newInstance(*args)
        } catch (_: InvocationTargetException) {
            null
        } catch (_: ReflectiveOperationException) {
            null
        }
    }
    return null
}

private fun areCompatible(parameterTypes: Array<Class<*>>, args: Array<out Any?>): Boolean {
    if (parameterTypes.size != args.size) return false
    return parameterTypes.indices.all { index ->
        isCompatible(parameterTypes[index], args[index])
    }
}

private fun isCompatible(parameterType: Class<*>, arg: Any?): Boolean {
    if (arg == null) return !parameterType.isPrimitive

    val argType = arg.javaClass
    if (parameterType.isAssignableFrom(argType)) return true

    return when (parameterType) {
        java.lang.Boolean.TYPE -> argType == java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> argType == java.lang.Byte::class.java
        java.lang.Short.TYPE -> argType == java.lang.Short::class.java
        java.lang.Integer.TYPE -> argType == java.lang.Integer::class.java
        java.lang.Long.TYPE -> argType == java.lang.Long::class.java
        java.lang.Float.TYPE -> argType == java.lang.Float::class.java
        java.lang.Double.TYPE -> argType == java.lang.Double::class.java
        java.lang.Character.TYPE -> argType == java.lang.Character::class.java
        else -> false
    }
}

@Suppress("UNCHECKED_CAST")
private fun AIAgent<*, *>.asAgent(): AIAgent<String, String> = this as AIAgent<String, String>
