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

@LLMDescription("Tools for controlling and inspecting the injected switch device.")
private class SwitchTools(
    private val device: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun setSwitch(
        @LLMDescription("Desired switch state: true means on, false means off.")
        state: Boolean,
    ): String {
        device.switch(state)
        return "Switch turned ${if (state) "on" else "off"}."
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = "Switch is ${if (device.isOn()) "on" else "off"}."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry {
        tools(SwitchTools(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You control a simple switch device through tools.
            For any request to turn the switch on, call the `switch` tool with `state=true`.
            For any request to turn the switch off, call the `switch` tool with `state=false`.
            For any request asking about the current state, call the `switchState` tool.
            Always use the tools for switch actions or status checks instead of guessing.
            Reply with one short natural-language sentence.
        """.trimIndent(),
        toolRegistry = tools,
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
