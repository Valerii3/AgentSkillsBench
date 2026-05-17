package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequestOnlyCallingTools
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfig

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling and inspecting a switch device.")
private class SwitchTools(private val device: Switch) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state. Use true for on and false for off.")
    fun switch(
        @LLMDescription("Desired switch state. True turns the switch on, false turns it off.")
        state: Boolean
    ): String {
        device.switch(state)
        return if (state) {
            "Switch turned on"
        } else {
            "Switch turned off"
        }
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (device.isOn()) "Switch is on" else "Switch is off"
}

private fun switchStrategy() = strategy<String, String>("switch-controller") {
    val callModel by nodeLLMRequestOnlyCallingTools()
    val executeTool by nodeExecuteTool()

    edge(nodeStart forwardTo callModel)
    edge(callModel forwardTo executeTool onToolCall { true })
    edge(callModel forwardTo nodeFinish onAssistantMessage { true })
    edge(executeTool forwardTo nodeFinish transformed { it.content.removeSurrounding("\"") })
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
        agentConfig = benchAgentConfig(
            systemPrompt =
                """
                You control a switch.
                Use the `switch` tool to turn it on or off.
                Use the `switchState` tool to read its current state.
                When a tool result answers the request, stop.
                """.trimIndent()
        ),
        strategy = switchStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
