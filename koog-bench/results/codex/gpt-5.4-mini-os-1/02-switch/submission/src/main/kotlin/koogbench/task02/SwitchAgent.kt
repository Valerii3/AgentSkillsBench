package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

public class Switch {
    @Volatile
    private var on: Boolean = false

    public fun switch(on: Boolean) {
        this.on = on
    }

    public fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a simple switch device.")
public class SwitchTools(
    private val switch: Switch,
) : ToolSet {

    @Tool(customName = "switch")
    @LLMDescription("Set the switch state.")
    public fun setSwitch(
        @LLMDescription("True turns the switch on; false turns it off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch turned on." else "Switch turned off."
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    public fun switchState(): String =
        if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
        }
}

public fun buildAgent(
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
        toolRegistry = toolRegistry,
        systemPrompt = """
            You control a simple switch.
            Use the switch tool to turn it on or off when the user asks.
            Use the switchState tool to report the current state.
            Respond briefly and naturally.
        """.trimIndent(),
        maxIterations = 5,
    ) {
        installExtraFeatures()
    }
}
