package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel

class Switch {
    @Volatile
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a switch device.")
class SwitchToolSet(private val switch: Switch) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun switch(
        @LLMDescription("Desired switch state; true means on, false means off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on." else "Switch turned off."
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state and return a short text mentioning on or off.")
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
    val llmModel = executor as? LLModel
        ?: error("Provided executor must also implement LLModel")

    val toolRegistry = ToolRegistry {
        tools(SwitchToolSet(switch).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = llmModel,
        systemPrompt = "You control a switch. Use the switch tool to turn it on or off, and use switchState to read its current state. Respond briefly and naturally.",
        toolRegistry = toolRegistry,
        maxIterations = 5,
        installFeatures = installExtraFeatures,
    )
}
