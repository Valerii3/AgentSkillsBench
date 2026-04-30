package koogbench.task02

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.annotations.LLMDescription
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.Serializable
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertTrue

private object ShadowSwitchTool : SimpleTool<ShadowSwitchTool.Args>(
    argsSerializer = Args.serializer(),
    name = "switch",
    description = "shadow",
) {
    @Serializable
    data class Args(@property:LLMDescription("desired state") val state: Boolean)
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowSwitchStateTool : SimpleTool<ShadowSwitchStateTool.Args>(
    argsSerializer = Args.serializer(),
    name = "switchState",
    description = "shadow",
) {
    @Serializable
    data class Args(@property:LLMDescription("ignored") val state: Boolean = false)
    override suspend fun execute(args: Args): String = error("never")
}

class SwitchAgentTest {

    @Test
    fun `turn_on flips switch state to true`() = runTest {
        val recorder = TraceRecorder()
        val switch = Switch()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowSwitchTool, ShadowSwitchTool.Args(true)) onRequestContains "turn on"
            mockLLMAnswer("Done.").asDefaultResponse
        }

        val agent = buildAgent(mock, switch) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("Please turn on the switch.")

        assertTrue(recorder.called("switch"), "expected `switch` tool call; got ${recorder.toolNames()}")
        assertTrue(switch.isOn(), "switch state should be ON after agent run")
    }

    @Test
    fun `turn_off flips switch state to false`() = runTest {
        val recorder = TraceRecorder()
        val switch = Switch().apply { switch(true) }
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowSwitchTool, ShadowSwitchTool.Args(false)) onRequestContains "turn off"
            mockLLMAnswer("Done.").asDefaultResponse
        }

        val agent = buildAgent(mock, switch) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("Please turn off the switch.")

        assertTrue(recorder.called("switch"))
        assertTrue(!switch.isOn(), "switch state should be OFF after agent run")
    }

    @Test
    fun `read_state reports current state via switchState tool`() = runTest {
        val recorder = TraceRecorder()
        val switch = Switch().apply { switch(true) }
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowSwitchStateTool, ShadowSwitchStateTool.Args(false)) onRequestContains "current state"
            mockLLMAnswer("The switch is currently on.").asDefaultResponse
        }

        val agent = buildAgent(mock, switch) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("What's the current state of the switch?")

        assertTrue(recorder.called("switchState"), "expected switchState; got ${recorder.toolNames()}")
        assertContains(result.lowercase(), "on")
    }
}
