package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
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
    @Tool
    @LLMDescription("Set the switch state. Use true for on and false for off.")
    fun switch(
        @LLMDescription("The target switch state: true means on, false means off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @Tool
    @LLMDescription("Read the current state of the switch.")
    fun switchState(): String =
        if (switch.isOn()) "Switch is on" else "Switch is off"
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("task02-switch-controller") {
            system(
                """
                You control a physical switch through tools.
                Decide whether the user wants the switch turned on, turned off, or its current state reported.
                For turning the switch on or off, call the `switch` tool exactly once with the correct boolean state.
                For checking the current state, call the `switchState` tool.
                Reply with one short natural-language sentence after using the appropriate tool.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
