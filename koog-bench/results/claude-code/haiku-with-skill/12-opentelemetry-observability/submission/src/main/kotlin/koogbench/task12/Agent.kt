package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.otel.features.OpenTelemetryFeature
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Create resource with service metadata
    val resource = Resource.create(
        mapOf(
            "service.name" to "koog-bench-observability",
            "service.version" to "1.0.0",
            "benchmark.task" to "12-opentelemetry-observability",
        )
    )

    // Create tracer provider with the provided exporter
    val tracerProvider = SdkTracerProvider.builder()
        .addSpanProcessor(SimpleSpanProcessor.create(spanExporter))
        .setResource(resource)
        .build()

    return GraphAIAgent<String, String> {
        // Install OpenTelemetry feature with the configured tracer provider
        install(OpenTelemetryFeature(tracerProvider))

        // Install extra features
        installExtraFeatures()

        // Define the processing node that executes the prompt
        node("processInput") {
            val input = input()
            executor.execute(input)
        }
    }
}
