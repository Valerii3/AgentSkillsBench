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
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling and reading the state of a switch device.")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state.")
    fun setSwitch(
        @LLMDescription("Desired switch state. Use true for on and false for off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String {
        return if (switch.isOn()) "Switch is on" else "Switch is off"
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
        llmModel = OpenAIModels.Chat.GPT4oMini,
        toolRegistry = toolRegistry,
        maxIterations = 6,
        systemPrompt = """
            You control a single switch device.
            Use the "switch" tool with state=true to turn it on.
            Use the "switch" tool with state=false to turn it off.
            Use the "switchState" tool to read the current state.
            Always use the appropriate tool before answering.
            Keep the final answer short.
        """.trimIndent(),
        installFeatures = installExtraFeatures,
    )
}
