package koogbench.task13

import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.core.feature.model.events.NodeExecutionCompletedEvent
import ai.koog.agents.core.feature.model.events.NodeExecutionStartingEvent
import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import koogbench.TraceRecorder
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TracingFilterAgentTest {

    @Test
    fun `returns_mocked_answer`() = runTest {
        val sink = mutableListOf<FeatureMessage>()
        val recorder = TraceRecorder()
        val agent = buildAgent(
            executor = getMockExecutor { mockLLMAnswer("Tracing is enabled.").asDefaultResponse },
            llmTraceSink = sink,
        ) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("confirm tracing")

        assertEquals("Tracing is enabled.", result)
        assertEquals("Tracing is enabled.", recorder.lastResult)
    }

    @Test
    fun `records_llm_call_events to sink`() = runTest {
        val sink = mutableListOf<FeatureMessage>()
        val agent = buildAgent(
            executor = getMockExecutor { mockLLMAnswer("OK").asDefaultResponse },
            llmTraceSink = sink,
        )

        agent.run("trace this")

        assertTrue(
            sink.any { it is LLMCallStartingEvent },
            "expected LLM start event in sink; got ${sink.map { it::class.simpleName }}",
        )
        assertTrue(
            sink.any { it is LLMCallCompletedEvent },
            "expected LLM completed event in sink; got ${sink.map { it::class.simpleName }}",
        )
    }

    @Test
    fun `filters_out_non_llm_events`() = runTest {
        val sink = mutableListOf<FeatureMessage>()
        val agent = buildAgent(
            executor = getMockExecutor { mockLLMAnswer("Filtered.").asDefaultResponse },
            llmTraceSink = sink,
        )

        agent.run("trace with filter")

        assertTrue(sink.isNotEmpty(), "sink should receive at least the LLM events")
        assertTrue(
            sink.none { it is NodeExecutionStartingEvent || it is NodeExecutionCompletedEvent },
            "node events must be filtered out; got ${sink.map { it::class.simpleName }}",
        )
        assertTrue(
            sink.all { it is LLMCallStartingEvent || it is LLMCallCompletedEvent },
            "only LLM call events are allowed; got ${sink.map { it::class.simpleName }}",
        )
    }
}
