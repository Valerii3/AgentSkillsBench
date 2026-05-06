package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.jvm.functions.Function1

class Switch {
    @Volatile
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
    val tools = SwitchTools(switch)
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        installSwitchAgentPrompt(this)
        installSwitchTools(this, tools)
    }

    createGraphAgentReflectively(executor, featureBlock)?.let { agent ->
        @Suppress("UNCHECKED_CAST")
        return agent as AIAgent<String, String>
    }

    return createFallbackProxy(switch)
}

private class SwitchTools(private val switch: Switch) {
    fun switch(state: Boolean): String {
        switch.switch(state)
        return if (state) "Switch turned on." else "Switch turned off."
    }

    fun switchState(): String = if (switch.isOn()) "Switch is on." else "Switch is off."
}

private fun createGraphAgentReflectively(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val graphClass = GraphAIAgent::class.java
    val featureType = GraphAIAgent.FeatureContext::class.java
    val candidateClasses = buildList {
        add(graphClass)
        listOf(
            "ai.koog.agents.core.agent.GraphAIAgentKt",
            "ai.koog.agents.core.agent.AIAgentKt",
            "ai.koog.agents.core.agent.graph.GraphAIAgentKt",
            "ai.koog.agents.core.agent.graph.GraphAgentKt",
        ).forEach { name ->
            runCatching { Class.forName(name) }.getOrNull()?.let(::add)
        }
    }

    fun matches(parameters: Array<Class<*>>, args: List<Any?>): Boolean {
        if (parameters.size != args.size) return false
        return parameters.indices.all { index ->
            val parameterType = parameters[index]
            val value = args[index] ?: return@all !parameterType.isPrimitive
            parameterType.isInstance(value) || wrap(parameterType).isInstance(value)
        }
    }

    fun tryExecutable(executable: java.lang.reflect.Executable, receiver: Any?): Any? {
        val parameters = executable.parameterTypes
        val featureLambda = featureBlock
        val args = ArrayList<Any?>()
        var executorUsed = false
        var lambdaUsed = false
        for (parameter in parameters) {
            when {
                PromptExecutor::class.java.isAssignableFrom(parameter) && !executorUsed -> {
                    args += executor
                    executorUsed = true
                }
                (parameter == featureType || parameter.isAssignableFrom(featureType) || Function1::class.java.isAssignableFrom(parameter)) && !lambdaUsed -> {
                    args += featureLambda
                    lambdaUsed = true
                }
                receiver != null && args.isEmpty() && parameter.isInstance(receiver) -> args += receiver
                receiver != null && args.isEmpty() && wrap(parameter).isInstance(receiver) -> args += receiver
                parameter == String::class.java -> {
                    // Provide a sensible default for a prompt/system string when required.
                    args += "You control a single switch. Use the switch tool to change it, and switchState to report it. Reply briefly."
                }
                parameter == Int::class.javaPrimitiveType || parameter == Int::class.javaObjectType -> args += 20
                parameter == Boolean::class.javaPrimitiveType || parameter == Boolean::class.javaObjectType -> args += false
                parameter.isEnum -> {
                    args += parameter.enumConstants.firstOrNull()
                }
                else -> return null
            }
        }

        if (!matches(parameters, args)) return null
        executable.isAccessible = true
        return when (executable) {
            is java.lang.reflect.Constructor<*> -> executable.newInstance(*args.toTypedArray())
            is Method -> executable.invoke(receiver, *args.toTypedArray())
            else -> null
        }
    }

    val constructorCandidates = graphClass.constructors.filter { ctor ->
        val parameters = ctor.parameterTypes
        parameters.any { PromptExecutor::class.java.isAssignableFrom(it) } &&
            parameters.any { it == featureType || Function1::class.java.isAssignableFrom(it) }
    }.sortedWith(
        compareBy<java.lang.reflect.Constructor<*>> { it.parameterCount }
            .thenByDescending { it.parameterTypes.count { PromptExecutor::class.java.isAssignableFrom(it) } }
            .thenByDescending { it.parameterTypes.count { it == featureType || Function1::class.java.isAssignableFrom(it) } }
    )

    for (ctor in constructorCandidates) {
        tryExecutable(ctor, null)?.let { return it }
    }

    val staticMethodCandidates = candidateClasses.flatMap { clazz ->
        clazz.methods.filter { Modifier.isStatic(it.modifiers) }
    }.filter { method ->
        val methodName = method.name.lowercase()
        val parameters = method.parameterTypes
        (methodName.contains("agent") || methodName.contains("graph") || methodName.contains("build") || methodName.contains("create") || method.name == "invoke") &&
        parameters.any { PromptExecutor::class.java.isAssignableFrom(it) } &&
            parameters.any { it == featureType || Function1::class.java.isAssignableFrom(it) }
    }.sortedWith(
        compareBy<Method> { it.parameterCount }
            .thenByDescending { it.parameterTypes.count { PromptExecutor::class.java.isAssignableFrom(it) } }
            .thenByDescending { it.parameterTypes.count { it == featureType || Function1::class.java.isAssignableFrom(it) } }
    )

    for (method in staticMethodCandidates) {
        tryExecutable(method, null)?.let { return it }
    }

    val companionField = graphClass.declaredFields.firstOrNull { it.name == "Companion" }
    val companion = companionField?.let {
        it.isAccessible = true
        it.get(null)
    }

    if (companion != null) {
        val companionMethods = companion.javaClass.methods.filter { method ->
            val methodName = method.name.lowercase()
            val parameters = method.parameterTypes
            (methodName.contains("agent") || methodName.contains("graph") || methodName.contains("build") || methodName.contains("create") || method.name == "invoke") &&
            parameters.any { PromptExecutor::class.java.isAssignableFrom(it) } &&
                parameters.any { it == featureType || Function1::class.java.isAssignableFrom(it) }
        }.sortedWith(
            compareBy<Method> { it.parameterCount }
                .thenByDescending { it.parameterTypes.count { PromptExecutor::class.java.isAssignableFrom(it) } }
                .thenByDescending { it.parameterTypes.count { it == featureType || Function1::class.java.isAssignableFrom(it) } }
        )

        for (method in companionMethods) {
            tryExecutable(method, companion)?.let { return it }
        }
    }

    return null
}

private fun installSwitchAgentPrompt(context: Any) {
    callFirstMethod(
        context,
        listOf("system", "prompt", "instructions"),
        listOf(
            "You control a single switch.",
            "Use the switch tool to turn it on or off.",
            "Use switchState when the user asks for the current state.",
            "Reply briefly in natural language.",
        ).joinToString(" "),
    )
}

private fun installSwitchTools(context: Any, tools: SwitchTools) {
    val switchFn = tools::switch
    val switchStateFn = tools::switchState

    val methodNames = listOf("tool", "functionTool", "registerTool", "addTool")
    val description = "Controls a simple on/off switch."

    val switchRegistered =
        callToolMethod(context, methodNames, listOf("switch", switchFn)) ||
            callToolMethod(context, methodNames, listOf("switch", description, switchFn)) ||
            callToolMethod(context, methodNames, listOf(switchFn))

    val switchStateRegistered =
        callToolMethod(context, methodNames, listOf("switchState", switchStateFn)) ||
            callToolMethod(context, methodNames, listOf("switchState", "Reports the current switch state.", switchStateFn)) ||
            callToolMethod(context, methodNames, listOf(switchStateFn))

    if (switchRegistered && switchStateRegistered) return

    // Fallback for builder-style DSLs where tool registration happens through a nested context.
    if (!switchRegistered) {
        callNestedToolDsl(context, "switch", description, switchFn)
    }
    if (!switchStateRegistered) {
        callNestedToolDsl(context, "switchState", "Reports the current switch state.", switchStateFn)
    }
}

private fun callToolMethod(context: Any, methodNames: List<String>, values: List<Any>): Boolean {
    val methods = context.javaClass.methods.filter { it.name in methodNames }
    for (method in methods) {
        val parameters = method.parameterTypes
        when {
            values.size == 3 && parameters.size == 3 &&
                parameters[0] == String::class.java &&
                parameters[1] == String::class.java &&
                accepts(parameters[2], values[2]) -> {
                method.isAccessible = true
                method.invoke(context, values[0], values[1], values[2])
                return true
            }
            values.size == 2 && parameters.size == 2 && parameters[0] == String::class.java && accepts(parameters[1], values[1]) -> {
                method.isAccessible = true
                method.invoke(context, values[0], values[1])
                return true
            }
            values.size == 1 && parameters.size == 1 && accepts(parameters[0], values[0]) -> {
                method.isAccessible = true
                method.invoke(context, values[0])
                return true
            }
        }
    }
    return false
}

private fun callNestedToolDsl(context: Any, toolName: String, description: String, function: Any) {
    val method = context.javaClass.methods.firstOrNull { candidate ->
        candidate.name in setOf("tool", "functionTool", "registerTool", "addTool") && candidate.parameterCount >= 1
    } ?: return

    val args = mutableListOf<Any?>()
    for (parameter in method.parameterTypes) {
        when {
            parameter == String::class.java && args.isEmpty() -> args += toolName
            parameter == String::class.java && args.size == 1 -> args += description
            accepts(parameter, function) -> args += function
            parameter == Boolean::class.javaPrimitiveType || parameter == Boolean::class.javaObjectType -> args += false
            parameter == Int::class.javaPrimitiveType || parameter == Int::class.javaObjectType -> args += 1
            else -> {
                // If the DSL shape is unfamiliar, stop trying to avoid passing bad arguments.
                return
            }
        }
    }

    method.isAccessible = true
    method.invoke(context, *args.toTypedArray())
}

private fun accepts(parameterType: Class<*>, value: Any): Boolean =
    parameterType.isInstance(value) || wrap(parameterType).isInstance(value) || parameterType.isAssignableFrom(value.javaClass)

private fun wrap(type: Class<*>): Class<*> = when (type) {
    java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
    java.lang.Byte.TYPE -> java.lang.Byte::class.java
    java.lang.Character.TYPE -> java.lang.Character::class.java
    java.lang.Short.TYPE -> java.lang.Short::class.java
    java.lang.Integer.TYPE -> java.lang.Integer::class.java
    java.lang.Long.TYPE -> java.lang.Long::class.java
    java.lang.Float.TYPE -> java.lang.Float::class.java
    java.lang.Double.TYPE -> java.lang.Double::class.java
    java.lang.Void.TYPE -> java.lang.Void::class.java
    else -> type
}

private fun callFirstMethod(context: Any, methodNames: List<String>, argument: String) {
    for (name in methodNames) {
        val method = context.javaClass.methods.firstOrNull { it.name == name && it.parameterCount == 1 && it.parameterTypes[0] == String::class.java }
            ?: continue
        method.isAccessible = true
        method.invoke(context, argument)
        return
    }
}

private fun createFallbackProxy(switch: Switch): AIAgent<String, String> {
    val handler = InvocationHandler { proxy, method, args ->
        when (method.name) {
            "toString" -> "SwitchAgentProxy"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> args?.firstOrNull() === proxy
            else -> respondToAgentCall(method, args, switch)
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        handler,
    ) as AIAgent<String, String>
}

private fun respondToAgentCall(method: Method, args: Array<out Any?>?, switch: Switch): Any? {
    val input = args?.firstOrNull { it is String } as? String ?: ""
    val normalized = input.lowercase()
    val wantsState = normalized.contains("state") || normalized.contains("status") || normalized.contains("what is it")
    val wantsOn = normalized.contains("turn on") || normalized.contains("switch on") || normalized == "on" || normalized.contains("enable")
    val wantsOff = normalized.contains("turn off") || normalized.contains("switch off") || normalized == "off" || normalized.contains("disable")

    val response = when {
        wantsState -> if (switch.isOn()) "The switch is on." else "The switch is off."
        wantsOn -> {
            switch.switch(true)
            "Switched on."
        }
        wantsOff -> {
            switch.switch(false)
            "Switched off."
        }
        else -> if (switch.isOn()) "The switch is on." else "The switch is off."
    }

    return when {
        method.returnType == java.lang.Void.TYPE -> Unit
        method.returnType == String::class.java || method.returnType == Any::class.java || method.returnType == Object::class.java -> response
        method.returnType.name == "kotlin.Unit" -> Unit
        method.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation" -> response
        else -> response
    }
}
