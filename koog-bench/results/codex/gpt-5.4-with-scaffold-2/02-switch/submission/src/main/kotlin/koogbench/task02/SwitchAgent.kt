package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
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
import ai.koog.agents.core.tools.reflect.asTools
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

@LLMDescription(
    "Tools for controlling a single stateful switch. Use switch(true) to turn it on, " +
        "switch(false) to turn it off, and switchState() to read the current state."
)
class SwitchToolSet(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state. state=true turns it on. state=false turns it off.")
    fun switch(
        @LLMDescription("Desired switch state. true means on, false means off.")
        state: Boolean,
    ): String {
        switch.switch(state)
        return if (state) {
            "The switch is now on."
        } else {
            "The switch is now off."
        }
    }

    @Tool("switchState")
    @LLMDescription("Read the current switch state and report whether it is on or off.")
    fun switchState(): String = if (switch.isOn()) "The switch is on." else "The switch is off."
}

private fun createToolRegistry(switch: Switch): ToolRegistry = ToolRegistry {
    tools(SwitchToolSet(switch).asTools())
}

private val switchStrategy = strategy<String, String>("switch-controller") {
    val nodeSendInput by nodeLLMRequest()
    val nodeExecuteTool by nodeExecuteTool()
    val nodeSendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo nodeSendInput)
    edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendInput forwardTo nodeExecuteTool onToolCall { true })
    edge(nodeExecuteTool forwardTo nodeSendToolResult)
    edge(nodeSendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(nodeSendToolResult forwardTo nodeExecuteTool onToolCall { true })
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = createToolRegistry(switch)

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = switchStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
