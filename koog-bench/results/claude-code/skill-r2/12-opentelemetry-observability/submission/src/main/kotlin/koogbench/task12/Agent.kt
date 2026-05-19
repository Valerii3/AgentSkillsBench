package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.OpenTelemetry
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
    val resource = Resource.create(
        mapOf(
            "service.name" to "koog-bench-observability",
            "service.version" to "1.0.0",
            "benchmark.task" to "12-opentelemetry-observability"
        )
    )

    val tracerProvider = SdkTracerProvider.builder()
        .setResource(resource)
        .addSpanProcessor(SimpleSpanProcessor(spanExporter))
        .build()

    return GraphAIAgent.builder<String, String>()
        .executor(executor)
        .installFeatures {
            install(OpenTelemetry(tracerProvider))
            installExtraFeatures()
        }
        .build()
}
