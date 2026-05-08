package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.serialization.Serializable

@Serializable
private data class SwitchArgs(val state: Boolean)

@Serializable
private data class EmptyArgs(val dummy: Int = 0)

private class SwitchTool(private val switch: Switch) : SimpleTool<SwitchArgs>(
    argsSerializer = SwitchArgs.serializer(),
    name = "switch",
    description = "Turn the switch on or off"
) {
    override suspend fun execute(args: SwitchArgs): String {
        switch.switch(args.state)
        return "Switch turned ${if (args.state) "on" else "off"}"
    }
}

private class SwitchStateTool(private val switch: Switch) : SimpleTool<EmptyArgs>(
    argsSerializer = EmptyArgs.serializer(),
    name = "switchState",
    description = "Get the current state of the switch"
) {
    override suspend fun execute(args: EmptyArgs): String {
        return if (switch.isOn()) "Switch is on" else "Switch is off"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = chatAgentStrategy<String, String>(
        tools = listOf(SwitchTool(switch), SwitchStateTool(switch)),
        systemPrompt = "You are a helpful assistant that controls a switch. Use the provided tools to turn the switch on, turn it off, or check its current state."
    )

    val agent = GraphAIAgent(
        promptExecutor = executor,
        strategy = strategy
    )

    agent.installExtraFeatures()

    return agent
}
