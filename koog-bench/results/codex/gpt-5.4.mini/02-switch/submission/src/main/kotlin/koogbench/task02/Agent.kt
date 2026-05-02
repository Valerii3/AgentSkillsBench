package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var state: Boolean = false

    fun switch(on: Boolean) {
        state = on
    }

    fun isOn(): Boolean = state
}

@LLMDescription("Tools for controlling a switch device")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool
    @LLMDescription("Sets the switch state")
    fun switch(@LLMDescription("state") state: Boolean): String {
        switch.switch(state)
        return "Switched to ${if (state) "on" else "off"}"
    }

    @Tool
    @LLMDescription("Reads the current switch state")
    fun switchState(): String = if (switch.isOn()) "Switch is on" else "Switch is off"
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(SwitchTools(switch).asTools()) }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You control a switch. Use tools to change its state or read the current state.",
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
