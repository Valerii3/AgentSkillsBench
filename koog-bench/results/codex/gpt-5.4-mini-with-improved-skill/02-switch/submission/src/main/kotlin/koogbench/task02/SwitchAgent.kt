package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Simple stateful switch device used by the benchmark.
 */
class Switch {
    private val on = AtomicBoolean(false)

    fun switch(on: Boolean) {
        this.on.set(on)
    }

    fun isOn(): Boolean = on.get()
}

@LLMDescription("Tools for controlling a simple on/off switch.")
class SwitchToolSet(private val switch: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use state=true for on and state=false for off.")
    fun switch(
        @LLMDescription("Desired switch state: true for on, false for off.") state: Boolean,
    ): String {
        switch.switch(state)
        return "Switch is now ${if (state) "on" else "off"}."
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the switch state and return text that says whether it is on or off.")
    fun switchState(): String = "Switch is ${if (switch.isOn()) "on" else "off"}."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchToolSet(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        systemPrompt = "You control a single switch device. Use switch to turn it on or off, use switchState to report the current state, and keep responses short and natural. Never invent the state; always read or set the provided switch.",
        temperature = 0.0,
        toolRegistry = toolRegistry,
        maxIterations = 4,
    ) {
        @Suppress("UNCHECKED_CAST")
        (this as GraphAIAgent.FeatureContext).installExtraFeatures()
    }
}
