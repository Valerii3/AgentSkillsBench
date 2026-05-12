package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.ToolCalls
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.agents.core.tools.reflect.tools
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for controlling a simple switch")
internal class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool
    @LLMDescription("Set the switch state")
    fun switch(
        @LLMDescription("True to turn the switch on, false to turn it off")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool
    @LLMDescription("Read the current switch state")
    fun switchState(): String = if (switch.isOn()) {
        "Switch is on."
    } else {
        "Switch is off."
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val model = LLModel(
        provider = LLMProvider.Ollama,
        id = "switch-controller",
        capabilities = listOf(
            LLMCapability.Completion,
            LLMCapability.Tools,
        ),
        contextLength = 4_096L,
        maxOutputTokens = 256L,
    )

    val tools = ToolRegistry {
        tools(SwitchTools(switch))
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = model,
        strategy = singleRunStrategy(ToolCalls.SEQUENTIAL),
        toolRegistry = tools,
        systemPrompt = """
            You control a single switch.
            Use the switch tool to turn it on or off.
            Use the switchState tool to read its current state.
            Reply with a short natural language sentence.
        """.trimIndent(),
        maxIterations = 4,
        installFeatures = installExtraFeatures,
    )
}
