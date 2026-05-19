package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var state: Boolean = false

    fun switch(on: Boolean) {
        state = on
    }

    fun isOn(): Boolean = state
}

@LLMDescription("Tools for controlling a stateful switch device.")
class SwitchTools(private val device: Switch) : ToolSet {
    @Tool
    @LLMDescription("Sets the switch state to on or off.")
    fun switch(
        @LLMDescription("True turns the switch on, false turns it off.")
        state: Boolean,
    ): String {
        device.switch(state)
        return "Switch turned ${if (state) "on" else "off"}"
    }

    @Tool
    @LLMDescription("Reads the current state of the switch.")
    fun switchState(): String = if (device.isOn()) {
        "Switch is on"
    } else {
        "Switch is off"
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You control a switch. Use the switch tool to change its state and switchState to read it.",
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
