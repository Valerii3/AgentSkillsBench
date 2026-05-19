package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

open class Switch {
    private var on: Boolean = false

    open fun switch(on: Boolean) {
        this.on = on
    }

    open fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling and reading the current state of a switch device.")
class SwitchTools(private val controlledSwitch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state to on or off.")
    fun switch(
        @LLMDescription("The desired switch state. True turns it on, false turns it off.")
        state: Boolean,
    ): String {
        controlledSwitch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String =
        if (controlledSwitch.isOn()) {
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
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You control a switch with tools.
            For requests to turn it on or off, call the `switch` tool with the matching boolean state.
            For requests asking for the current state, call the `switchState` tool.
            After using tools, answer briefly with the result.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
