package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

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
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installExtraFeatures()
        registerSwitchTools(switch)
    }

    return constructGraphAgent(executor, featureBlock)
}

private fun constructGraphAgent(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("switch-agent") {
            system(
                "You control a switch device. Use the switch tool to set the state and " +
                    "use switchState to read it. Respond briefly and naturally."
            )
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 6,
    )

    val agentClass = GraphAIAgent::class.java

    for (ctor in agentClass.constructors.sortedBy { it.parameterCount }) {
        val args = runCatching { buildArgumentList(ctor.parameterTypes, executor, config, featureBlock) }.getOrNull()
        if (args != null) {
            val created = runCatching {
                @Suppress("UNCHECKED_CAST")
                ctor.newInstance(*args.toTypedArray()) as AIAgent<String, String>
            }.getOrNull()
            if (created != null) return created
        }
    }

    val companion = runCatching {
        val field = agentClass.getDeclaredField("Companion")
        field.isAccessible = true
        field.get(null)
    }.getOrNull()

    if (companion != null) {
        for (method in companion.javaClass.methods
            .filter { it.name == "invoke" || it.name == "create" || it.name == "build" }
            .sortedBy { it.parameterCount }
        ) {
            val args = runCatching { buildArgumentList(method.parameterTypes, executor, config, featureBlock) }.getOrNull()
            if (args != null) {
                val created = runCatching {
                    @Suppress("UNCHECKED_CAST")
                    method.invoke(companion, *args.toTypedArray()) as AIAgent<String, String>
                }.getOrNull()
                if (created != null) return created
            }
        }
    }

    error("Unable to construct GraphAIAgent with the available Koog runtime")
}

private fun buildArgumentList(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): List<Any?>? {
    val args = ArrayList<Any?>(parameterTypes.size)
    for (parameterType in parameterTypes) {
        when {
            parameterType.isAssignableFrom(executor.javaClass) ||
                parameterType.isAssignableFrom(PromptExecutor::class.java) -> args += executor

            parameterType.isAssignableFrom(config.javaClass) -> args += config

            isFunctionType(parameterType) -> args += featureBlock

            parameterType == String::class.java -> args += "switch-agent"

            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> args += 6

            parameterType == Boolean::class.javaPrimitiveType || parameterType == Boolean::class.javaObjectType -> args += false

            else -> return null
        }
    }
    return args
}

private fun isFunctionType(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.") || Function::class.java.isAssignableFrom(type)

private fun GraphAIAgent.FeatureContext.registerSwitchTools(switch: Switch) {
    this.invokeToolRegistration(
        toolName = "switch",
        arguments = listOf(
            { state: Boolean ->
                switch.switch(state)
                if (state) "Switch turned on." else "Switch turned off."
            },
        ),
        description = "Set the switch state.",
    )

    this.invokeToolRegistration(
        toolName = "switchState",
        arguments = listOf(
            {
                if (switch.isOn()) "Switch is on." else "Switch is off."
            },
        ),
        description = "Read the current switch state.",
    )
}

private fun Any.invokeToolRegistration(
    toolName: String,
    arguments: List<Any>,
    description: String,
) {
    val methods = javaClass.methods.filter { method ->
        method.name in setOf("tool", "registerTool", "function", "registerFunction", "defineTool")
    }

    for (method in methods) {
        val parameterTypes = method.parameterTypes
        when (parameterTypes.size) {
            2 -> {
                if (parameterTypes[0] == String::class.java && isFunctionType(parameterTypes[1])) {
                    for (argument in arguments) {
                        if (runCatching { method.invoke(this, toolName, argument) }.isSuccess) return
                    }
                }
            }

            3 -> {
                if (parameterTypes[0] == String::class.java &&
                    parameterTypes[1] == String::class.java &&
                    isFunctionType(parameterTypes[2])
                ) {
                    for (argument in arguments) {
                        if (runCatching { method.invoke(this, toolName, description, argument) }.isSuccess) return
                    }
                }
            }
        }
    }

    error("Unable to register tool '$toolName' on ${javaClass.name}")
}
