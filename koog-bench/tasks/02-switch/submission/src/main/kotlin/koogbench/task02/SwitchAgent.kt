package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Array as ReflectArray
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val SYSTEM_PROMPT = """
You control a single stateful switch device.
Decide whether the user wants to turn the switch on, turn it off, or read the current state.
Always use the provided tools instead of guessing.
Use `switch` with `state=true` to turn it on.
Use `switch` with `state=false` to turn it off.
Use `switchState` to read the current state.
After the tool call, reply with a short natural-language answer.
"""

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val builderLambda: (Any) -> Unit = { context ->
        applyPromptIfPossible(context)
        registerTools(context, SwitchTools(switch))
        @Suppress("UNCHECKED_CAST")
        installExtraFeatures(context as GraphAIAgent.FeatureContext)
    }

    @Suppress("UNCHECKED_CAST")
    return constructGraphAgent(executor, builderLambda) as AIAgent<String, String>
}

private class SwitchTools(private val switch: Switch) {
    fun switch(state: Boolean): String {
        switch.switch(state)
        return "The switch is now ${if (state) "on" else "off"}."
    }

    fun switchState(): String = "The switch is ${if (switch.isOn()) "on" else "off"}."
}

private fun constructGraphAgent(executor: PromptExecutor, builderLambda: (Any) -> Unit): Any {
    val graphClass = GraphAIAgent::class.java
    tryConstructors(graphClass.declaredConstructors.toList(), executor, builderLambda)?.let { return it }

    val companion = runCatching { graphClass.getDeclaredField("Companion") }.getOrNull()
        ?.apply { isAccessible = true }
        ?.get(null)
    if (companion != null) {
        tryFactoryMethods(companion.javaClass.methods.toList(), companion, graphClass, executor, builderLambda)?.let { return it }
    }

    tryFactoryMethods(graphClass.methods.toList(), null, graphClass, executor, builderLambda)?.let { return it }

    error("Unable to construct GraphAIAgent for task 02.")
}

private fun tryConstructors(
    constructors: List<Constructor<*>>,
    executor: PromptExecutor,
    builderLambda: (Any) -> Unit,
): Any? {
    val ordered = constructors.sortedBy { it.parameterCount }
    for (constructor in ordered) {
        val args = mapParameters(constructor.parameterTypes, executor, builderLambda) ?: continue
        runCatching {
            constructor.isAccessible = true
            constructor.newInstance(*args)
        }.getOrNull()?.let { return it }
    }
    return null
}

private fun tryFactoryMethods(
    methods: List<Method>,
    receiver: Any?,
    graphClass: Class<*>,
    executor: PromptExecutor,
    builderLambda: (Any) -> Unit,
): Any? {
    val ordered = methods
        .filter { method ->
            method.returnType != Void.TYPE &&
                graphClass.isAssignableFrom(method.returnType) &&
                (receiver != null || Modifier.isStatic(method.modifiers))
        }
        .sortedBy { it.parameterCount }

    for (method in ordered) {
        val args = mapParameters(method.parameterTypes, executor, builderLambda) ?: continue
        runCatching {
            method.isAccessible = true
            method.invoke(receiver, *args)
        }.getOrNull()?.let { return it }
    }
    return null
}

private fun mapParameters(
    parameterTypes: kotlin.Array<Class<*>>,
    executor: PromptExecutor,
    builderLambda: (Any) -> Unit,
): kotlin.Array<Any?>? {
    val arguments = arrayOfNulls<Any>(parameterTypes.size)
    var usedExecutor = false
    var usedBuilder = false
    val promptObject by lazy(LazyThreadSafetyMode.NONE) { buildPromptObject() }

    for (index in parameterTypes.indices) {
        val type = parameterTypes[index]
        val value =
            when {
                !usedExecutor && type.isAssignableFrom(executor.javaClass) -> {
                    usedExecutor = true
                    executor
                }

                !usedExecutor && type.isAssignableFrom(PromptExecutor::class.java) -> {
                    usedExecutor = true
                    executor
                }

                !usedBuilder && type.name == "kotlin.jvm.functions.Function1" -> {
                    usedBuilder = true
                    builderLambda
                }

                type == String::class.java -> SYSTEM_PROMPT.trimIndent()

                type.simpleName.contains("Prompt", ignoreCase = true) ||
                    type.name.contains(".prompt.", ignoreCase = true) -> promptObject

                else -> return null
            }
        arguments[index] = value
    }

    return if (usedExecutor && usedBuilder) arguments else null
}

private fun buildPromptObject(): Any? {
    val promptDslClass = runCatching { Class.forName("ai.koog.prompt.dsl.PromptKt") }.getOrNull() ?: return null
    val promptMethod = promptDslClass.methods.firstOrNull { method ->
        Modifier.isStatic(method.modifiers) &&
            method.name == "prompt" &&
            method.parameterCount == 2 &&
            method.parameterTypes[0] == String::class.java &&
            method.parameterTypes[1].name == "kotlin.jvm.functions.Function1"
    } ?: return null

    val builderLambda: (Any) -> Unit = { builder ->
        invokeStringSetter(
            receiver = builder,
            candidateNames = listOf("system", "instructions", "text"),
            value = SYSTEM_PROMPT.trimIndent(),
        )
    }

    return runCatching { promptMethod.invoke(null, "switch-agent", builderLambda) }.getOrNull()
}

private fun applyPromptIfPossible(context: Any) {
    if (invokeStringSetter(context, listOf("systemPrompt", "instructions"), SYSTEM_PROMPT.trimIndent())) {
        return
    }

    val promptObject = buildPromptObject() ?: return
    invokeObjectSetter(context, listOf("prompt", "setPrompt"), promptObject)
}

private fun registerTools(context: Any, tools: Any) {
    val candidates = context.javaClass.methods
        .filter { it.name == "tools" || it.name == "tool" }
        .sortedBy { it.parameterCount }

    for (method in candidates) {
        val params = method.parameterTypes
        val success = runCatching {
            when {
                params.size == 1 && params[0].isAssignableFrom(tools.javaClass) -> {
                    method.invoke(context, tools)
                    true
                }

                params.size == 1 && Collection::class.java.isAssignableFrom(params[0]) -> {
                    method.invoke(context, listOf(tools))
                    true
                }

                params.size == 1 && Iterable::class.java.isAssignableFrom(params[0]) -> {
                    method.invoke(context, listOf(tools))
                    true
                }

                params.size == 1 && params[0].isArray -> {
                    val array = ReflectArray.newInstance(params[0].componentType, 1)
                    ReflectArray.set(array, 0, tools)
                    method.invoke(context, array)
                    true
                }

                else -> false
            }
        }.getOrDefault(false)

        if (success) {
            return
        }
    }

    error("Unable to register switch tools on GraphAIAgent.")
}

private fun invokeStringSetter(receiver: Any, candidateNames: List<String>, value: String): Boolean {
    val method = receiver.javaClass.methods.firstOrNull { method ->
        method.name in candidateNames &&
            method.parameterCount == 1 &&
            method.parameterTypes[0] == String::class.java
    } ?: return false

    return runCatching { method.invoke(receiver, value) }.isSuccess
}

private fun invokeObjectSetter(receiver: Any, candidateNames: List<String>, value: Any): Boolean {
    val method = receiver.javaClass.methods.firstOrNull { method ->
        method.name in candidateNames &&
            method.parameterCount == 1 &&
            method.parameterTypes[0].isAssignableFrom(value.javaClass)
    } ?: return false

    return runCatching { method.invoke(receiver, value) }.isSuccess
}
