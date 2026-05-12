package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Modifier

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
    fun setSwitch(state: Boolean): String {
        switch.switch(state)
        return if (state) {
            "Switch turned on."
        } else {
            "Switch turned off."
        }
    }

    fun readSwitchState(): String =
        if (switch.isOn()) "The switch is on." else "The switch is off."

    val config = AIAgentConfig(
        prompt = prompt("switch-agent") {
            system(
                """
                You control a simple switch device.
                If the user wants the switch on, use the `switch` tool with state=true.
                If the user wants the switch off, use the `switch` tool with state=false.
                If the user wants the current state, use the `switchState` tool.
                Keep the final answer short and natural.
                """.trimIndent(),
            )
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 8,
    )

    val agent = createGraphAgent(executor, config) { context ->
        registerTool(context, "switch", ::setSwitch)
        registerTool(context, "switchState", ::readSwitchState)
        with(context) {
            installExtraFeatures()
        }
    }

    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: (GraphAIAgent.FeatureContext) -> Unit,
): Any {
    val graphClass = GraphAIAgent::class.java
    val constructors = (graphClass.constructors.asList() + graphClass.declaredConstructors.asList())
        .distinctBy { it.parameterTypes.joinToString("#") { type -> type.name } }
        .sortedByDescending { it.parameterCount }

    for (constructor in constructors) {
        val args = buildConstructorArgs(constructor.parameterTypes, executor, config, features)
        if (args != null) {
            try {
                return constructor.newInstance(*args)
            } catch (_: Throwable) {
                // Try the next constructor shape.
            }
        }
    }

    val methodCandidates = (graphClass.methods.asList() + graphClass.declaredMethods.asList())
        .distinctBy { method ->
            buildString {
                append(method.name)
                append('(')
                append(method.parameterTypes.joinToString(",") { it.name })
                append("):")
                append(method.returnType.name)
            }
        }
        .filter { method ->
            Modifier.isStatic(method.modifiers) &&
                AIAgent::class.java.isAssignableFrom(method.returnType)
        }
        .sortedByDescending { it.parameterCount }

    for (method in methodCandidates) {
        val args = buildConstructorArgs(method.parameterTypes, executor, config, features)
        if (args != null) {
            try {
                val result = method.invoke(null, *args)
                if (result != null) {
                    return result
                }
            } catch (_: Throwable) {
                // Try the next factory shape.
            }
        }
    }

    graphClass.declaredClasses.firstOrNull { it.simpleName == "Companion" }?.let { companionClass ->
        val companionField = runCatching { graphClass.getDeclaredField("Companion") }.getOrNull()
        val companionInstance = companionField?.let {
            runCatching {
                it.isAccessible = true
                it.get(null)
            }.getOrNull()
        }

        if (companionInstance != null) {
            val companionMethods = (companionClass.methods.asList() + companionClass.declaredMethods.asList())
                .distinctBy { method ->
                    buildString {
                        append(method.name)
                        append('(')
                        append(method.parameterTypes.joinToString(",") { it.name })
                        append("):")
                        append(method.returnType.name)
                    }
                }
                .filter { method -> AIAgent::class.java.isAssignableFrom(method.returnType) }
                .sortedByDescending { it.parameterCount }

            for (method in companionMethods) {
                val args = buildConstructorArgs(method.parameterTypes, executor, config, features)
                if (args != null) {
                    try {
                        val result = method.invoke(companionInstance, *args)
                        if (result != null) {
                            return result
                        }
                    } catch (_: Throwable) {
                        // Try the next factory shape.
                    }
                }
            }
        }
    }

    error("Unable to construct GraphAIAgent with the available runtime constructors")
}

private fun buildConstructorArgs(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: (GraphAIAgent.FeatureContext) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var executorSet = false
    var configSet = false
    var featuresSet = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type.isAssignableFrom(executor.javaClass) || type.name == PromptExecutor::class.java.name -> {
                args[index] = executor
                executorSet = true
            }

            type.isAssignableFrom(config.javaClass) || type.name == AIAgentConfig::class.java.name -> {
                args[index] = config
                configSet = true
            }

            type.isAssignableFrom(features.javaClass) || type.name.startsWith("kotlin.jvm.functions.Function") -> {
                args[index] = features
                featuresSet = true
            }

            type == java.lang.Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> {
                args[index] = false
            }

            type == java.lang.Integer::class.javaPrimitiveType || type == java.lang.Integer::class.java -> {
                args[index] = 0
            }

            type == java.lang.String::class.java -> {
                args[index] = ""
            }

            else -> return null
        }
    }

    return if (executorSet && configSet && featuresSet) args else null
}

private fun registerTool(
    context: GraphAIAgent.FeatureContext,
    publicName: String,
    function: Any,
) {
    val methods = (context.javaClass.methods.asList() + context.javaClass.declaredMethods.asList())
        .distinctBy { method ->
            buildString {
                append(method.name)
                append('(')
                append(method.parameterTypes.joinToString(",") { it.name })
                append("):")
                append(method.returnType.name)
            }
        }
        .filter { method ->
            method.parameterTypes.any { it == java.lang.String::class.java } &&
                method.parameterTypes.any { type ->
                    type.isAssignableFrom(function.javaClass) ||
                        type.name.startsWith("kotlin.jvm.functions.Function") ||
                        type.name == "kotlin.reflect.KFunction"
                }
        }
        .sortedByDescending { it.parameterCount }

    for (method in methods) {
        val args = buildToolInvocationArgs(method.parameterTypes, publicName, function)
        if (args != null) {
            try {
                method.isAccessible = true
                method.invoke(context, *args)
                return
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }
    }

    error("Unable to register tool '$publicName' on ${context.javaClass.name}")
}

private fun buildToolInvocationArgs(
    parameterTypes: Array<Class<*>>,
    publicName: String,
    function: Any,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return null

    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var functionSet = false
    var nameSet = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type == java.lang.String::class.java && !nameSet -> {
                args[index] = publicName
                nameSet = true
            }

            type.isAssignableFrom(function.javaClass) ||
                type.name.startsWith("kotlin.jvm.functions.Function") ||
                type.name == "kotlin.reflect.KFunction" -> {
                args[index] = function
                functionSet = true
            }

            type == java.lang.String::class.java -> {
                args[index] = ""
            }

            type == java.lang.Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> {
                args[index] = false
            }

            type == java.lang.Integer::class.javaPrimitiveType || type == java.lang.Integer::class.java -> {
                args[index] = 0
            }

            !type.isPrimitive -> {
                args[index] = null
            }

            else -> return null
        }
    }

    return if (nameSet && functionSet) args else null
}
