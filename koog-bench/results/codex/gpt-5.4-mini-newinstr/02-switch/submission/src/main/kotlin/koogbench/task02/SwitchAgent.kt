package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.Tool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.ext.agent.AIAgentStrategies
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

class Switch {
    @Volatile
    private var on: Boolean = false

    @Synchronized
    fun switch(on: Boolean) {
        this.on = on
    }

    @Synchronized
    fun isOn(): Boolean = on
}

@Serializable
private data class SwitchArgs(val state: Boolean)

private class SwitchTool(private val switch: Switch) :
    SimpleTool<SwitchArgs>(SwitchArgs.serializer(), "switch", "Set the switch state to on or off.") {
    override suspend fun execute(args: SwitchArgs): String {
        switch.switch(args.state)
        return if (args.state) "Switch is on." else "Switch is off."
    }
}

private class SwitchStateTool(private val switch: Switch) :
    SimpleTool<Tool.EmptyArgs>(Tool.EmptyArgs.serializer(), "switchState", "Read the current switch state.") {
    override suspend fun execute(args: Tool.EmptyArgs): String =
        if (switch.isOn()) "The switch is on." else "The switch is off."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val tools = ToolRegistry.builder()
        .tool(SwitchTool(switch))
        .tool(SwitchStateTool(switch))
        .build()

    return AIAgent.builder()
        .promptExecutor(executor)
        .toolRegistry(tools)
        .systemPrompt(
            "You control a switch. Use the switch tool to turn it on or off, " +
                "use switchState to read its state, and reply with a short natural-language sentence."
        )
        .graphStrategy(AIAgentStrategies.reActStrategy())
        .install(installExtraFeatures)
        .build()
}
