package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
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

@LLMDescription("Tools for controlling and inspecting a switch device")
private class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state to on or off")
    fun switch(
        @LLMDescription("Desired switch state: true means on, false means off")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state")
    fun switchState(): String = if (switch.isOn()) "Switch is on" else "Switch is off"
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch).asTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("switch-controller") {
            system(
                """
                You control a switch device.
                Use the `switch` tool to change the switch state.
                Use the `switchState` tool to read the current switch state.
                For requests to turn the switch on, call `switch` with `state=true`.
                For requests to turn the switch off, call `switch` with `state=false`.
                For requests asking about the current state, call `switchState` and return its result.
                Always use the tools instead of guessing.
                """.trimIndent(),
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(ToolCalls.SINGLE_RUN_SEQUENTIAL),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
