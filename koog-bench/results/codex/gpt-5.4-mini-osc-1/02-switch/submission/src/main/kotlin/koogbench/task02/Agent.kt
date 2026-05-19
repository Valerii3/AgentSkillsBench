package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.asTools
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool
    @LLMDescription("Set the switch state.")
    fun switch(
        @LLMDescription("True turns the switch on; false turns it off.") state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is on" else "Switch is off"
    }

    @Tool
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (switch.isOn()) "Switch is on" else "Switch is off"
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        executor = executor,
        toolRegistry = SwitchTools(switch).asTools(),
        installExtraFeatures = installExtraFeatures,
    )
