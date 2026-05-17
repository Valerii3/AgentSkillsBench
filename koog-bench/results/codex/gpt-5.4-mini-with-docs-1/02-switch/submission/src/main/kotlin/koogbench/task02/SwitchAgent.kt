package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

private class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state to on or off.")
    fun switch(
        @LLMDescription("True to turn the switch on, false to turn it off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String {
        return if (switch.isOn()) "Switch is on." else "Switch is off."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = "You control a simple switch. Use the switch tool to turn it on or off, and use switchState to report whether it is on or off. Reply briefly and naturally.",
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
