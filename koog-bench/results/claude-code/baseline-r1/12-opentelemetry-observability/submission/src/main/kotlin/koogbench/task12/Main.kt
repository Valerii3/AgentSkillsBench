package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetryConfig
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.opentelemetry.semconv.ServiceAttributes

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.start<String, String> {
        executor(executor)

        // Create resource with required service metadata
        val resource = Resource.builder()
            .put(ServiceAttributes.SERVICE_NAME, "koog-bench-observability")
            .put(ServiceAttributes.SERVICE_VERSION, "1.0.0")
            .put("benchmark.task", "12-opentelemetry-observability")
            .build()

        // Create a tracer provider with the custom resource
        val tracerProvider = SdkTracerProvider.builder()
            .setResource(resource)
            .addSpanProcessor(io.opentelemetry.sdk.trace.export.SimpleSpanProcessor(spanExporter))
            .build()

        // Install OpenTelemetry feature with the configured tracer provider
        features {
            install(OpenTelemetry) {
                tracerProvider = tracerProvider
            }
        }

        // Install extra features if provided
        features(installExtraFeatures)
    }
}
