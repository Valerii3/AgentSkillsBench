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

@LLMDescription("Tools for controlling and reading the state of a binary switch.")
private class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use state=true to turn it on and state=false to turn it off.")
    fun setSwitch(
        @LLMDescription("Desired switch state: true for on, false for off.")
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
    @LLMDescription("Read the current switch state and return whether it is on or off.")
    fun switchState(): String = if (switch.isOn()) {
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

    return AIAgent(
        promptExecutor = executor,
        systemPrompt = """
            You control a simple binary switch for the user.
            Decide whether the user wants to:
            - turn the switch on
            - turn the switch off
            - read the current switch state
            
            Available tools:
            - switch(state: Boolean): set the switch state
            - switchState(): read the current state
            
            Rules:
            - Always use a tool before answering.
            - Never invent the switch state.
            - For requests to turn it on, call switch with state=true.
            - For requests to turn it off, call switch with state=false.
            - For status or state questions, call switchState.
            - Reply with one short natural-language sentence.
        """.trimIndent(),
        llmModel = OpenAIModels.Chat.GPT4o,
        temperature = 0.0,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
