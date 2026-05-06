package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.model.PromptExecutor

public class Switch {
    private var on: Boolean = false

    public fun switch(on: Boolean) {
        this.on = on
    }

    public fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a switch")
public class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state")
    public fun switch(
        @LLMDescription("Desired switch state")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on" else "Switch turned off"
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state")
    public fun switchState(): String =
        if (switch.isOn()) "Switch is on" else "Switch is off"
}

public fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch).asTools())
    }

    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = "You control a switch. Use the switch tool to change it and switchState to read its current value.",
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
