package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteTool
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.nodeLLMSendToolResult
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onToolCall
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

@LLMDescription("Tools for controlling and reading a simple on/off switch.")
class SwitchTools(private val device: Switch) : ToolSet {
    @Tool(customName = "switch")
    @LLMDescription("Set the switch state. Use true for on and false for off.")
    fun switch(@LLMDescription("Desired switch state.") state: Boolean): String {
        device.switch(state)
        return if (state) {
            "Switch turned on."
        } else {
            "Switch turned off."
        }
    }

    @Tool(customName = "switchState")
    @LLMDescription("Read the current switch state.")
    fun switchState(): String = if (device.isOn()) "The switch is on." else "The switch is off."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry {
        tools(SwitchTools(switch))
    }

    val agentConfig = AIAgentConfig(
        prompt = prompt("switch-controller") {
            system(
                """
                You control a single switch with two tools:
                - switch(state: Boolean): set the switch on or off
                - switchState(): read whether the switch is on or off

                Decide whether the user wants to turn the switch on, turn it off, or check its state.
                Use the appropriate tool for every request before answering.
                Reply with a short natural-language answer.
                """.trimIndent()
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 8,
    )

    val graph = strategy<String, String>("switch-controller") {
        val callLlm by nodeLLMRequest()
        val executeTool by nodeExecuteTool()
        val sendToolResult by nodeLLMSendToolResult()

        edge(nodeStart forwardTo callLlm)
        edge(callLlm forwardTo nodeFinish onAssistantMessage { true })
        edge(callLlm forwardTo executeTool onToolCall { true })
        edge(executeTool forwardTo sendToolResult)
        edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
        edge(sendToolResult forwardTo executeTool onToolCall { true })
    }

    return GraphAIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = graph,
        toolRegistry = toolRegistry,
        installFeatures = installExtraFeatures,
    )
}
