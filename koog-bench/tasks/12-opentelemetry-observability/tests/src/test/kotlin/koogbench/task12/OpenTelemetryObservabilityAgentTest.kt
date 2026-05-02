package koogbench.task12

import ai.koog.agents.features.eventHandler.feature.EventHandler
import ai.koog.agents.testing.feature.withTesting
import ai.koog.agents.testing.tools.getMockExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.common.CompletableResultCode
import io.opentelemetry.sdk.trace.data.SpanData
import io.opentelemetry.sdk.trace.export.SpanExporter
import koogbench.TraceRecorder
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OpenTelemetryObservabilityAgentTest {

    @Test
    fun `exports_spans while returning mocked answer`() = runTest {
        val exporter = RecordingSpanExporter()
        val recorder = TraceRecorder()
        val mock = getMockExecutor {
            mockLLMAnswer("Telemetry is wired.").asDefaultResponse
        }
        val agent = buildAgent(mock, exporter) {
            withTesting()
            install(EventHandler, recorder.eventHandlerConfig)
        }

        val result = agent.run("Confirm observability")

        assertEquals("Telemetry is wired.", result)
        eventually("expected at least one exported OpenTelemetry span") {
            exporter.spans().isNotEmpty()
        }
        assertTrue(recorder.errors.isEmpty(), "agent errors: ${recorder.errors}")
        assertEquals("Telemetry is wired.", recorder.lastResult)
    }

    @Test
    fun `resource_attributes include service and benchmark metadata`() = runTest {
        val exporter = RecordingSpanExporter()
        val mock = getMockExecutor {
            mockLLMAnswer("Observed.").asDefaultResponse
        }
        val agent = buildAgent(mock, exporter)

        agent.run("Generate spans")

        eventually("expected exported spans with configured resource attributes") {
            exporter.spans().any { span ->
                val attributes = span.resource.attributes
                attributes[AttributeKey.stringKey("service.name")] == "koog-bench-observability" &&
                    attributes[AttributeKey.stringKey("service.version")] == "1.0.0" &&
                    attributes[AttributeKey.stringKey("benchmark.task")] == "12-opentelemetry-observability"
            }
        }
    }

    private suspend fun eventually(message: String, block: suspend () -> Boolean) {
        repeat(100) {
            if (block()) return
            delay(20)
        }
        assertTrue(block(), message)
    }
}

private class RecordingSpanExporter : SpanExporter {
    private val collectedSpans = mutableListOf<SpanData>()

    fun spans(): List<SpanData> = synchronized(collectedSpans) {
        collectedSpans.toList()
    }

    override fun export(spans: MutableCollection<SpanData>): CompletableResultCode {
        synchronized(collectedSpans) {
            collectedSpans += spans
        }
        return CompletableResultCode.ofSuccess()
    }

    override fun flush(): CompletableResultCode = CompletableResultCode.ofSuccess()

    override fun shutdown(): CompletableResultCode = CompletableResultCode.ofSuccess()
}
