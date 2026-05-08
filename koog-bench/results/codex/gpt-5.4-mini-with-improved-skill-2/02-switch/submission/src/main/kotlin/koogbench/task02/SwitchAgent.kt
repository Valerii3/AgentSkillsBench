package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

public class Switch {
    private var on: Boolean = false

    public fun switch(on: Boolean) {
        this.on = on
    }

    public fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling and inspecting a switch.")
class SwitchToolSet(
    private val switch: Switch,
) : ToolSet {

    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use state=true to turn it on and state=false to turn it off.")
    fun setSwitch(
        @LLMDescription("True to turn the switch on; false to turn it off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool
    @LLMDescription("Read the current switch state and return a short text that says whether it is on or off.")
    fun switchState(): String {
        return if (switch.isOn()) "The switch is on." else "The switch is off."
    }
}

private val defaultSwitchModel: LLModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Tools,
        LLMCapability.ToolChoice,
    ),
    contextLength = 128_000,
)

public fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchToolSet(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = defaultSwitchModel,
        toolRegistry = toolRegistry,
        systemPrompt = """
            You control a physical switch.
            If the user asks to turn it on or off, use the switch tool.
            If the user asks for the current state or status, use the switchState tool.
            Reply with a short natural-language confirmation after using tools.
        """.trimIndent(),
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
