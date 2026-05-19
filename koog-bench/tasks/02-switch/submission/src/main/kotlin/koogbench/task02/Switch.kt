package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var state = false

    fun switch(on: Boolean) {
        state = on
    }

    fun isOn(): Boolean = state
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = GraphAIAgent.builder<String, String>(executor)
        .prompt(prompt {
            system("""You are a helpful assistant that controls a switch device.
                |You have access to two tools:
                |- 'switch': takes a boolean 'state' argument to turn the switch on (true) or off (false)
                |- 'switchState': reads the current state of the switch
                |
                |When the user asks to turn the switch on/off or check its state, use the appropriate tool.
                |Always respond naturally to the user about what action was taken or what the current state is.""".trimMargin())
        })
        .tools(mapOf(
            "switch" to { args: Map<String, Any> ->
                val state = args["state"] as Boolean
                switch.switch(state)
                if (state) "Switch turned on" else "Switch turned off"
            },
            "switchState" to { _: Map<String, Any> ->
                if (switch.isOn()) "The switch is currently on" else "The switch is currently off"
            }
        ))
        .build()

    agent.features(installExtraFeatures)
    return agent
}
