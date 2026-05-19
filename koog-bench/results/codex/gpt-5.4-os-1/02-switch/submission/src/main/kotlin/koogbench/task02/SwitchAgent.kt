package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription("Tools for reading and controlling a single on/off switch device.")
public class SwitchTools(
    private val switch: Switch,
) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun setSwitch(
        @LLMDescription("Desired switch state. True means on, false means off.")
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
    fun switchState(): String {
        return if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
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

    val systemPrompt = """
        You control a single switch device through tools.
        Decide whether the user wants to:
        - turn the switch on
        - turn the switch off
        - check the current switch state

        Rules:
        - Always use the tools for switch actions and status reads.
        - Use the tool named "switch" to change state, passing the boolean argument "state".
        - Use the tool named "switchState" to read the current state.
        - Do not pretend you know the state without calling the read tool.
        - Keep the final answer short and natural.
        - If the user asks to turn it on, call switch with state=true.
        - If the user asks to turn it off, call switch with state=false.
    """.trimIndent()

    val agentConfig = AIAgentConfig(
        prompt = prompt("switch-controller") {
            system(systemPrompt)
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 6,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
