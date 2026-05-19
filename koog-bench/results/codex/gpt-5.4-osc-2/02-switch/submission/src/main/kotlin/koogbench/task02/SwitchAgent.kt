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

@LLMDescription("Tools for controlling and reading the state of a switch.")
class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun setSwitchState(
        @LLMDescription("The state to set. True means on, false means off.")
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
    @LLMDescription("Read the current state of the switch.")
    fun switchState(): String =
        if (switch.isOn()) {
            "Switch is on."
        } else {
            "Switch is off."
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You control a single switch through tools.
            For every request about turning the switch on, turning it off, or checking its status,
            call the appropriate tool instead of answering from memory.
            Reply with a short natural-language confirmation after the tool call.
        """.trimIndent(),
        toolRegistry = toolRegistry,
        temperature = 0.0,
        maxIterations = 4,
    ) {
        installExtraFeatures()
    }
}
