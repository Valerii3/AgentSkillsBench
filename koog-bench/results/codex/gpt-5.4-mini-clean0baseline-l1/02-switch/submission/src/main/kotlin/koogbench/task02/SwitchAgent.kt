package koogbench.task02

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.annotations.Tool
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import java.util.concurrent.atomic.AtomicBoolean

class Switch {
    private val on = AtomicBoolean(false)

    fun switch(on: Boolean) {
        this.on.set(on)
    }

    fun isOn(): Boolean = on.get()
}

private class SwitchTools(private val switch: Switch) {
    @Tool(name = "switch")
    suspend fun switch(state: Boolean): String {
        switch.switch(state)
        return if (state) "Switch is on." else "Switch is off."
    }

    @Tool(name = "switchState")
    suspend fun switchState(): String =
        if (switch.isOn()) "The switch is on." else "The switch is off."
}

fun buildAgent(
    executor: PromptExecutor,
    switch: Switch,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val prompt = prompt("switch-agent") {
        system(
            """
            You control a simple switch.
            If the user asks to turn it on, call switch with state=true.
            If the user asks to turn it off, call switch with state=false.
            If the user asks for the current state, call switchState.
            Reply briefly and naturally.
            """.trimIndent()
        )
    }

    val agent = AIAgent(
        config = AIAgentConfig(
            prompt = prompt,
        ),
        executor = executor,
        tools = listOf(SwitchTools(switch)),
    )

    agent.installExtraFeatures()
    return agent
}
