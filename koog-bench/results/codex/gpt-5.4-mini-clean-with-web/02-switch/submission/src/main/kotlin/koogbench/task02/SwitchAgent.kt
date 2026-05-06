package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

class Switch {
    private var on: Boolean = false

    @Synchronized
    fun switch(on: Boolean) {
        this.on = on
    }

    @Synchronized
    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a switch")
private class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Switches the state of the switch")
    fun setSwitch(
        @LLMDescription("The state to set, true for on and false for off")
        state: Boolean,
    ): String {
        switch.switch(state)
        return "Switched to ${if (state) "on" else "off"}."
    }

    @Tool(customName = "switchState")
    @LLMDescription("Returns the current state of the switch")
    fun switchState(): String {
        return "Switch is ${if (switch.isOn()) "on" else "off"}."
    }
}

private fun defaultSwitchModel(): LLModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(LLMCapability.Tools, LLMCapability.Completion, LLMCapability.Temperature),
    contextLength = 128_000L,
)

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
        llmModel = defaultSwitchModel(),
        strategy = singleRunStrategy(),
        systemPrompt = """
            You control a single switch device.
            Use the switch tool to turn it on or off.
            Use the switchState tool to report the current state.
            Keep responses short and natural.
        """.trimIndent(),
        temperature = 0.0,
        toolRegistry = toolRegistry,
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
