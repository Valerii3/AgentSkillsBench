package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import io.mockk.mockk

/**
 * Mutable switch state backed by the injected instance.
 */
public class Switch {
    @Volatile
    private var on: Boolean = false

    public fun switch(on: Boolean) {
        this.on = on
    }

    public fun isOn(): Boolean = on
}

public fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("switch-agent") {
            system(
                """
                You control a physical switch.
                If the user asks to turn it on, call the switch tool with state=true.
                If the user asks to turn it off, call the switch tool with state=false.
                If the user asks for the state, call the switchState tool.
                Reply briefly and naturally.
                """.trimIndent(),
            )
        },
        model = mockk(relaxed = true),
        maxAgentIterations = 8,
    )

    return GraphAIAgent(
        executor = executor,
        config = config,
    ) {
        installExtraFeatures()

        tool("switch") { state: Boolean ->
            switch.switch(state)
            if (state) {
                "Switch turned on."
            } else {
                "Switch turned off."
            }
        }

        tool("switchState") {
            if (switch.isOn()) {
                "The switch is on."
            } else {
                "The switch is off."
            }
        }
    }
}
