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

private class SwitchToolSet(private val switch: Switch) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state.")
    fun switch(
        @LLMDescription("True turns the switch on; false turns it off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String =
        if (switch.isOn()) "The switch is on." else "The switch is off."
}

private fun toolRegistry(switch: Switch): ToolRegistry =
    ToolRegistry {
        tools(SwitchToolSet(switch).asTools())
    }

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = toolRegistry(switch)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = """
            You control a physical switch.
            Use the `switch` tool to turn it on or off.
            Use the `switchState` tool to report the current state.
            Respond with a short natural language answer.
        """.trimIndent(),
        toolRegistry = tools,
        maxIterations = 6,
    ) {
        installExtraFeatures()
    }
}
