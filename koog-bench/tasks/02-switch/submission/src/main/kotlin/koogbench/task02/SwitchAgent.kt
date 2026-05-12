package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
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

@LLMDescription("Tools for controlling a simple switch")
class SwitchToolSet(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state.")
    fun switch(
        @LLMDescription("Desired switch state. true means on, false means off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is now on." else "Switch is now off."
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (switch.isOn()) "Switch is on." else "Switch is off."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: ai.koog.agents.core.agent.GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchToolSet(switch).asTools())
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You control a switch.
            Use the switch tool to turn it on or off.
            Use switchState to report its current state.
            Keep responses short and natural.
        """.trimIndent(),
        maxIterations = 10,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
