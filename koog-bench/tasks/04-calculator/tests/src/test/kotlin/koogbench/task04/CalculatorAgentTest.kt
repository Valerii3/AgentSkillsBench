package koogbench.task04

import ai.koog.agents.core.tools.SimpleTool
import ai.koog.agents.core.tools.Tool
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

/**
 * Shadow tools matching the JSON schema produced by reflective @Tool methods
 * `plus/minus/multiply/divide(a: Float, b: Float): String`.
 */
private abstract class ShadowMath(name: String) :
    SimpleTool<ShadowMath.Args>(argsSerializer = Args.serializer(), name = name, description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("a") val a: Float, @property:LLMDescription("b") val b: Float)
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowPlus : ShadowMath("plus")
private object ShadowMinus : ShadowMath("minus")
private object ShadowMultiply : ShadowMath("multiply")

class CalculatorAgentTest {

    @Test
    fun `single tool call answers 7 plus 5`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowPlus, ShadowPlus.Args(7f, 5f)) onRequestContains "7 plus 5"
            mockLLMAnswer("The answer is 12.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("What is 7 plus 5?")
        assertTrue(recorder.called("plus"), "expected plus; got ${recorder.toolNames()}")
        assertContains(result, "12")
    }

    @Test
    fun `sequential calls plus then multiply`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            // First step: call plus(10, 20)
            mockLLMToolCall(ShadowPlus, ShadowPlus.Args(10f, 20f)) onRequestContains "(10 + 20)"
            // After plus result, the prompt history will contain "30.0"; trigger multiply.
            mockLLMToolCall(ShadowMultiply, ShadowMultiply.Args(30f, 2f)) onRequestContains "30.0"
            mockLLMAnswer("The answer is 60.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run("What is (10 + 20) * 2?")
        val names = recorder.toolNames()
        assertTrue(names.contains("plus"), "expected plus; got $names")
        assertTrue(names.contains("multiply"), "expected multiply; got $names")
        assertContains(result, "60")
    }

    @Test
    fun `parallel calls dispatched in single LLM step`() = runTest {
        val recorder = TraceRecorder()
        @Suppress("UNCHECKED_CAST")
        val pair1 = (ShadowPlus to ShadowPlus.Args(3f, 4f)) as Pair<Tool<ShadowMath.Args, *>, ShadowMath.Args>
        @Suppress("UNCHECKED_CAST")
        val pair2 = (ShadowMinus to ShadowMinus.Args(8f, 2f)) as Pair<Tool<ShadowMath.Args, *>, ShadowMath.Args>

        val mock = getMockExecutor {
            mockLLMToolCall(listOf(pair1, pair2)) onRequestContains "at the same time"
            mockLLMAnswer("Plus is 7, minus is 6.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        agent.run("Compute both (3+4) and (8-2) at the same time.")
        val names = recorder.toolNames()
        assertTrue(names.contains("plus") && names.contains("minus"), "expected both plus and minus; got $names")
    }
}
