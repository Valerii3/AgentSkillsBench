package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var state: Boolean = false

    fun switch(on: Boolean) {
        state = on
    }

    fun isOn(): Boolean = state
}

@LLMDescription("Tools for controlling a switch")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool
    @LLMDescription("Switches the state of the switch to on or off")
    fun switch(
        @LLMDescription("The desired state. True turns the switch on, false turns it off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return "Switch turned ${if (state) "on" else "off"}."
    }

    @Tool
    @LLMDescription("Returns the current state of the switch")
    fun switchState(): String {
        return "Switch is ${if (switch.isOn()) "on" else "off"}."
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
        executor = executor,
        systemPrompt = """
            You control a single switch.
            If the user asks to turn it on or off, use the switch tool.
            If the user asks for its current state, use the switchState tool.
            Reply briefly in natural language.
        """.trimIndent(),
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
