package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.ToolSet
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for interacting with a simple on or off switch.")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool
    @LLMDescription("Set the switch state. Use true for on and false for off.")
    fun switch(
        @LLMDescription("Desired switch state. true means on, false means off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "The switch is now on."
        } else {
            "The switch is now off."
        }
    }

    @Tool
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (switch.isOn()) "The switch is on." else "The switch is off."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val systemPrompt = """
        You control a single switch through tools.
        Always use tools to satisfy the user request.
        If the user wants the switch turned on, call the switch tool with state=true.
        If the user wants the switch turned off, call the switch tool with state=false.
        If the user asks for the current status or whether it is on or off, call the switchState tool.
        After using the needed tool, reply with one short natural-language sentence.
    """.trimIndent()

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(systemPrompt, maxIterations = 4),
        toolRegistry = ToolRegistry {
            tools(SwitchTools(switch))
        },
    ) {
        installExtraFeatures()
    }
}
