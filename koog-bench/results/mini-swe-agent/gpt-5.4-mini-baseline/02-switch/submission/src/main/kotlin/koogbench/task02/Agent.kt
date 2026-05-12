package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.tool.ToolSet
import ai.koog.agents.core.agent.tool.asTools
import ai.koog.agents.core.agent.tool.llmDescription
import ai.koog.agents.core.agent.tool.tool
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

class SwitchTools(private val switch: Switch) : ToolSet {
    @tool(name = "switch")
    @llmDescription("Set the switch state to on or off.")
    fun switch(state: Boolean): String {
        switch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @tool(name = "switchState")
    @llmDescription("Read the current switch state.")
    fun switchState(): String = if (switch.isOn()) "Switch is on" else "Switch is off"
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        toolRegistry = SwitchTools(switch).asTools(),
        installExtraFeatures = installExtraFeatures,
    )
}
