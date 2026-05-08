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

class SwitchTools(
    private val controlledSwitch: Switch,
) : ToolSet {
    @Tool
    @LLMDescription("Set the switch state. state=true turns it on and state=false turns it off.")
    fun switch(
        @LLMDescription("Desired switch state.") state: Boolean,
    ): String {
        controlledSwitch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool
    @LLMDescription("Read the current switch state.")
    fun switchState(): String =
        if (controlledSwitch.isOn()) "Switch is on." else "Switch is off."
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
            You control a single stateful switch.
            Use the tool named switch to change the switch state.
            Use the tool named switchState to read the current switch state.
            Do not guess the state and do not answer without calling a tool first.
            After the tool result, reply with one short natural-language sentence.
            """.trimIndent(),
        maxIterations = 10,
    ) {
        installExtraFeatures()
    }
}
