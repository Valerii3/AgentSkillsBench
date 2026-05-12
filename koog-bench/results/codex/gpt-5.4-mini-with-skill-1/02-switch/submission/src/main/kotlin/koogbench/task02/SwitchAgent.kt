package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    @Volatile
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a single switch")
class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool
    @LLMDescription("Set the switch state")
    fun switch(
        @LLMDescription("True for on, false for off") state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "Switch is on"
        } else {
            "Switch is off"
        }
    }

    @Tool
    @LLMDescription("Read the current switch state")
    fun switchState(): String {
        return if (switch.isOn()) {
            "Switch is on"
        } else {
            "Switch is off"
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = chatAgentStrategy(),
        toolRegistry = toolRegistry,
        systemPrompt = "You control a single switch. Use the switch tool to turn it on or off, and switchState to read it. Reply with a short natural language sentence.",
        maxIterations = 5,
        installFeatures = installExtraFeatures,
    )
}
