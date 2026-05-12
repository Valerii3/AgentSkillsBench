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
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling and reading the state of a simple switch.")
private class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use state=true to turn it on and state=false to turn it off.")
    fun switch(
        @LLMDescription("Desired switch state: true for on, false for off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "The switch is now on."
        } else {
            "The switch is now off."
        }
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String =
        if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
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
        systemPrompt =
            """
            You control a single switch through tools.
            For requests to turn it on or off, call the switch tool with the requested state.
            For requests asking about the current state, call switchState.
            Always use the tools instead of guessing.
            After any tool call, answer with a short natural-language response.
            """.trimIndent(),
        maxIterations = 8,
        installFeatures = {
            installExtraFeatures()
        },
    )
}
