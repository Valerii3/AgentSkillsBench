package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.build<String, String> {
        executor = executor

        tool("switch") { args ->
            val state = (args["state"] as? String)?.toBoolean() ?: false
            switch.switch(state)
            if (state) "Switch turned on" else "Switch turned off"
        }

        tool("switchState") {
            if (switch.isOn()) "The switch is on" else "The switch is off"
        }

        installExtraFeatures()
    }
}
