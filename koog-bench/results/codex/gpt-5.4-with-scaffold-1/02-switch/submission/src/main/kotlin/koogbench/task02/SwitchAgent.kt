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

@LLMDescription("Tools for controlling and inspecting a single on/off switch.")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun switch(
        @LLMDescription("The state to set: true for on, false for off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "The switch is now on."
        } else {
            "The switch is now off."
        }
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state and report whether it is on or off.")
    fun switchState(): String =
        if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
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

    val systemPrompt =
        """
        You control a single switch through tools.
        Use the `switch` tool to turn it on or off.
        Use the `switchState` tool whenever the user asks for the current status or state.
        Always use a tool before answering.
        Keep the final reply short and natural.
        """.trimIndent()

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        systemPrompt = systemPrompt,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
