package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.dsl.builder.AIAgentNodeDelegate
import ai.koog.agents.core.environment.SafeTool
import ai.koog.agents.core.tools.ToolArgs
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.core.tools.Tool as KoogTool
import ai.koog.agents.core.tools.annotations.Tool as ToolAnnotation
import ai.koog.agents.core.tools.reflect.ToolSet
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import ai.koog.serialization.typeToken

class Switch {
    private var on: Boolean = false

    fun switch(on: Boolean) {
        this.on = on
    }

    fun isOn(): Boolean = on
}

class SwitchTools(private val switch: Switch) : ToolSet {
    @ToolAnnotation(customName = "switch")
    @LLMDescription("Change the state of the switch.")
    fun switch(@LLMDescription("Desired switch state.") state: Boolean): String {
        switch.switch(state)
        return if (state) {
            "Switch turned on"
        } else {
            "Switch turned off"
        }
    }

    @ToolAnnotation(customName = "switchState")
    @LLMDescription("Read the current state of the switch.")
    fun switchState(): String = if (switch.isOn()) {
        "Switch is on"
    } else {
        "Switch is off"
    }
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val toolRegistry = ToolRegistry(SwitchTools(switch).asTools())
    val switchTool = toolRegistry.getTool("switch") as KoogTool<Boolean, String>
    val switchStateTool = toolRegistry.getTool("switchState") as KoogTool<ToolArgs.Empty, String>

    val config = AIAgentConfig(
        prompt = prompt("switch-agent") {
            system("Control a switch device using tools.")
        },
        model = LLModel(LLMProvider.OpenAI, "noop"),
        maxAgentIterations = 3,
    )

    return AIAgent.builder()
        .promptExecutor(executor)
        .toolRegistry(toolRegistry)
        .agentConfig(config)
        .graphStrategy("switch-controller") { graphBuilder ->
            graphBuilder
                .withInput(String::class.java)
                .withOutput(String::class.java)
                .apply {
                    val dispatch by AIAgentNodeDelegate(
                        "switch-dispatch",
                        typeToken<String>(),
                        typeToken<String>(),
                    ) { ctx, input, _ ->
                        routeInput(
                            input = input,
                            ctx = ctx,
                            switchTool = switchTool,
                            switchStateTool = switchStateTool,
                        )
                    }

                    edge(nodeStart.forwardTo(dispatch))
                    edge(dispatch.forwardTo(nodeFinish))
                }
                .build()
        }
        .install(installExtraFeatures)
        .build()
}

private fun routeInput(
    input: String,
    ctx: ai.koog.agents.core.agent.context.AIAgentGraphContextBase,
    switchTool: KoogTool<Boolean, String>,
    switchStateTool: KoogTool<ToolArgs.Empty, String>,
): String {
    val normalized = input.lowercase()
    return when {
        "off" in normalized -> executeSwitch(ctx, switchTool, false)
        "state" in normalized || "status" in normalized || "current" in normalized || "what is" in normalized ->
            executeSwitchState(ctx, switchStateTool)
        else -> executeSwitch(ctx, switchTool, "on" in normalized)
    }
}

private fun executeSwitch(
    ctx: ai.koog.agents.core.agent.context.AIAgentGraphContextBase,
    switchTool: KoogTool<Boolean, String>,
    state: Boolean,
): String {
    val result = ctx.executeSingleTool(switchTool, state, false)
    return result.content
}

private fun executeSwitchState(
    ctx: ai.koog.agents.core.agent.context.AIAgentGraphContextBase,
    switchStateTool: KoogTool<ToolArgs.Empty, String>,
): String {
    val result: SafeTool.Result<String> = ctx.executeSingleTool(switchStateTool, ToolArgs.Empty(), false)
    return result.content
}
