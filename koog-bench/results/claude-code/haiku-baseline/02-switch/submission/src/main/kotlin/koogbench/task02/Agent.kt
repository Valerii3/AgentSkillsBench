package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent(executor) {
        // Register switch control tool
        registerTool("switch") { args: Map<String, Any?> ->
            val state = args["state"] as Boolean
            switch.switch(state)
            "Switch turned ${if (state) "on" else "off"}"
        }

        // Register switch state query tool
        registerTool("switchState") {
            "The switch is ${if (switch.isOn()) "on" else "off"}"
        }

        // Install extra features from caller
        installExtraFeatures()
    }
}
