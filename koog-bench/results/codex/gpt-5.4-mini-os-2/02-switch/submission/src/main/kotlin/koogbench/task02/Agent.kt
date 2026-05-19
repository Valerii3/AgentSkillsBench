package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

@LLMDescription("A stateful switch device")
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
    @Tool
    @LLMDescription("Switches the state of the switch")
    public fun switch(
        @LLMDescription("The state to set: true for on, false for off")
        state: Boolean,
    ): String {
        switch.switch(state)
        return "Switched to ${if (state) "on" else "off"}"
    }

    @Tool
    @LLMDescription("Returns the current state of the switch")
    public fun switchState(): String = if (switch.isOn()) {
        "Switch is on"
    } else {
        "Switch is off"
    }
}

public fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch).asTools())
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("switch-agent") {
            system(
                "You control a switch. Use the switch tool to turn it on or off, " +
                    "and use switchState to report whether it is on or off.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 10,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
