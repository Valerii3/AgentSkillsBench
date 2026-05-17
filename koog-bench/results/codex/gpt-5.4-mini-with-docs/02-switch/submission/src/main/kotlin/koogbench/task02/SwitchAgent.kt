package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    @Volatile
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

private const val SWITCH_SYSTEM_PROMPT = """
    You control a single switch.
    Use the switch tool to turn it on or off.
    Use the switchState tool to report whether it is on or off.
    Reply briefly in natural language.
""".trimIndent()

@LLMDescription("Tools for controlling a simple switch device")
private class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state to on or off")
    fun setSwitch(
        @LLMDescription("Desired switch state")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "Switch turned on."
        } else {
            "Switch turned off."
        }
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state")
    fun switchState(): String {
        return if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = SWITCH_SYSTEM_PROMPT,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
