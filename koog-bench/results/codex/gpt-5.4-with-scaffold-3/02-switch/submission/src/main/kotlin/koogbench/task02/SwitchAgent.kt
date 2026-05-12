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

@LLMDescription("Tools for controlling and reading a simple switch device.")
class SwitchToolSet(
    private val switch: Switch,
) : ToolSet {
    @Tool("switch")
    @LLMDescription("Set the switch state. Use true to turn it on and false to turn it off.")
    fun switch(
        @LLMDescription("The target switch state: true for on, false for off.")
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
    @LLMDescription("Read the current switch state.")
    fun switchState(): String =
        if (switch.isOn()) {
            "The switch is on."
        } else {
            "The switch is off."
        }
}

private fun createToolRegistry(switch: Switch): ToolRegistry = ToolRegistry {
    tools(SwitchToolSet(switch).asTools())
}

private val switchAgentStrategy = strategy<String, String>("switch-agent-strategy") {
    val request by nodeLLMRequest()
    val executeTool by nodeExecuteTool()
    val sendToolResult by nodeLLMSendToolResult()

    edge(nodeStart forwardTo request)
    edge(request forwardTo nodeFinish onAssistantMessage { true })
    edge(request forwardTo executeTool onToolCall { true })
    edge(executeTool forwardTo sendToolResult)
    edge(sendToolResult forwardTo nodeFinish onAssistantMessage { true })
    edge(sendToolResult forwardTo executeTool onToolCall { true })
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
        strategy = switchAgentStrategy,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
