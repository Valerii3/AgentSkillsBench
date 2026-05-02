package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeExecuteMultipleTools
import ai.koog.agents.core.dsl.extension.nodeLLMRequestMultiple
import ai.koog.agents.core.dsl.extension.nodeLLMSendMultipleToolResults
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.dsl.extension.onMultipleToolCalls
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

@LLMDescription("Tools to manage a switch")
class SwitchTools(private val switch: Switch) : ToolSet {
    @Tool
    @LLMDescription("Set switch state")
    fun switch(@LLMDescription("Target switch state") state: Boolean): String {
        switch.switch(state)
        return if (state) "Switch set to on" else "Switch set to off"
    }

    @Tool
    @LLMDescription("Read current switch state")
    fun switchState(): String = if (switch.isOn()) "Switch is on" else "Switch is off"
}

private val switchStrategy = strategy<String, String>("switch-controller") {
    val callLLM by nodeLLMRequestMultiple()
    val executeTools by nodeExecuteMultipleTools(parallelTools = true)
    val sendResults by nodeLLMSendMultipleToolResults()

    edge(nodeStart forwardTo callLLM)
    edge((callLLM forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
    edge((callLLM forwardTo executeTools) onMultipleToolCalls { true })
    edge(executeTools forwardTo sendResults)
    edge((sendResults forwardTo executeTools) onMultipleToolCalls { true })
    edge((sendResults forwardTo nodeFinish) transformed { it.first() } onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry { tools(SwitchTools(switch).asTools()) }
    val cfg = AIAgentConfig(
        prompt = prompt("switch-controller") {
            system(
                "You control a switch with tools. Use `switch` to change state and `switchState` to report current state.",
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 50,
    )

    return AIAgent(
        promptExecutor = executor,
        strategy = switchStrategy,
        agentConfig = cfg,
        toolRegistry = toolRegistry,
    ) {
        installExtraFeatures()
    }
}
