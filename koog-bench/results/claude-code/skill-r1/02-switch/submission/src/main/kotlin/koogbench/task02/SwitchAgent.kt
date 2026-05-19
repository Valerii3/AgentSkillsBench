package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tool.Tool
import ai.koog.agents.core.tool.ToolParameter
import ai.koog.agents.core.tool.ToolResult
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>(executor)
        .systemPrompt(
            """You are a helpful assistant that controls a switch device.
            |The user will ask you to turn the switch on, turn it off, or check its current state.
            |Use the available tools to perform the requested operation and respond naturally.
            """.trimMargin()
        )
        .addTool(SwitchTool(switch))
        .addTool(SwitchStateTool(switch))
        .installFeatures(installExtraFeatures)
        .build()
}

class SwitchTool(private val switch: Switch) : Tool {
    override fun getName(): String = "switch"
    override fun getDescription(): String = "Set the switch state to on or off"

    override fun getParameters(): List<ToolParameter> {
        return listOf(
            ToolParameter("state", "boolean", "The desired state of the switch (true for on, false for off)", true)
        )
    }

    override fun execute(args: Map<String, Any>): ToolResult {
        val state = when (args["state"]) {
            is Boolean -> args["state"] as Boolean
            is String -> (args["state"] as String).lowercase() == "true"
            else -> return ToolResult.error("Invalid state argument")
        }

        switch.switch(state)
        val message = if (state) "Switch turned on" else "Switch turned off"
        return ToolResult.success(message)
    }
}

class SwitchStateTool(private val switch: Switch) : Tool {
    override fun getName(): String = "switchState"
    override fun getDescription(): String = "Get the current state of the switch"

    override fun getParameters(): List<ToolParameter> {
        return emptyList()
    }

    override fun execute(args: Map<String, Any>): ToolResult {
        val state = if (switch.isOn()) "on" else "off"
        return ToolResult.success("The switch is currently $state")
    }
}
