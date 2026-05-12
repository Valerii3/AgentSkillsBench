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
    @Volatile
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a simple switch")
private class SwitchToolSet(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state.")
    fun switch(
        @LLMDescription("Desired switch state")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "The switch is on."
        } else {
            "The switch is off."
        }
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (switch.isOn()) {
        "The switch is on."
    } else {
        "The switch is off."
    }
}

private fun createToolRegistry(switch: Switch): ToolRegistry = ToolRegistry {
    tools(SwitchToolSet(switch).asTools())
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createToolRegistry(switch)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = """
            You control a physical switch.
            If the user asks to turn it on or off, call the switch tool.
            If the user asks for the current state, call switchState.
            Reply briefly and naturally.
        """.trimIndent(),
        temperature = 0.0,
        maxIterations = 5,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
