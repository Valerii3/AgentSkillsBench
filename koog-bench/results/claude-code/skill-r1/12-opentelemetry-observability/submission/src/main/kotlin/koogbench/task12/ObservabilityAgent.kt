package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.graphAgent
import ai.koog.agents.features.opentelemetry.openTelemetry
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.BatchSpanProcessor
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return graphAgent(
        input = { it },
        executor = executor,
    ) {
        // Create a Resource with required service metadata
        val resource = Resource.builder()
            .put("service.name", "koog-bench-observability")
            .put("service.version", "1.0.0")
            .put("benchmark.task", "12-opentelemetry-observability")
            .build()

        // Create a TracerProvider with the resource and span processor
        val tracerProvider = SdkTracerProvider.builder()
            .setResource(resource)
            .addSpanProcessor(BatchSpanProcessor.builder(spanExporter).build())
            .build()

        // Install OpenTelemetry feature with the configured tracer provider
        openTelemetry(tracerProvider)

        // Install extra features provided by caller
        installExtraFeatures()
    }
}
