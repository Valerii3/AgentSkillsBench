package koogbench.task03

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

private abstract class ShadowToneTool(name: String) :
    SimpleTool<ShadowToneTool.Args>(argsSerializer = Args.serializer(), name = name, description = "shadow") {
    @Serializable
    data class Args(@property:LLMDescription("text") val text: String)
    override suspend fun execute(args: Args): String = error("never")
}

private object ShadowPositive : ShadowToneTool("positive_tone_analyzer")
private object ShadowNegative : ShadowToneTool("negative_tone_analyzer")
private object ShadowNeutral : ShadowToneTool("neutral_tone_analyzer")

class ToneAgentTest {

    private val positiveText = "I love this product!"
    private val negativeText = "Awful service, hate the app."
    private val neutralText = "It is a chair."

    @Test
    fun `positive routes to positive_tone_analyzer`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowPositive, ShadowToneTool.Args(positiveText)) onRequestEquals positiveText
            mockLLMAnswer("The text has a positive tone.") onRequestContains "positive tone"
            mockLLMAnswer("Done.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run(positiveText)
        assertTrue(recorder.called("positive_tone_analyzer"), "got ${recorder.toolNames()}")
        assertContains(result, "positive")
    }

    @Test
    fun `negative routes to negative_tone_analyzer`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowNegative, ShadowToneTool.Args(negativeText)) onRequestEquals negativeText
            mockLLMAnswer("The text has a negative tone.") onRequestContains "negative tone"
            mockLLMAnswer("Done.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run(negativeText)
        assertTrue(recorder.called("negative_tone_analyzer"))
        assertContains(result, "negative")
    }

    @Test
    fun `neutral routes to neutral_tone_analyzer`() = runTest {
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMToolCall(ShadowNeutral, ShadowToneTool.Args(neutralText)) onRequestEquals neutralText
            mockLLMAnswer("The text has a neutral tone.") onRequestContains "neutral tone"
            mockLLMAnswer("Done.").asDefaultResponse
        }
        val agent = buildAgent(mock) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }
        val result = agent.run(neutralText)
        assertTrue(recorder.called("neutral_tone_analyzer"))
        assertContains(result, "neutral")
    }
}
