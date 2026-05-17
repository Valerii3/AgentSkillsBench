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
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a switch.")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state to on or off.")
    fun switch(
        @LLMDescription("The target switch state: true for on, false for off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return "Switched ${if (state) "on" else "off"}"
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = "Switch is ${if (switch.isOn()) "on" else "off"}"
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You control a switch with two tools.
            Use the `switch` tool whenever the user asks to turn the switch on or off.
            Use the `switchState` tool whenever the user asks for the current state.
            After using a tool, answer briefly with the result.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
