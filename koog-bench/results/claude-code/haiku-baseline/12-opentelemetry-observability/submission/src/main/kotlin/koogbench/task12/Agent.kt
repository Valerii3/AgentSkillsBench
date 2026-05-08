package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.OpenTelemetry
import ai.koog.agents.features.opentelemetry.OpenTelemetryConfig
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.semconv.ServiceAttributes

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.create(executor) {
        val resource = Resource.builder()
            .put(ServiceAttributes.SERVICE_NAME, "koog-bench-observability")
            .put(ServiceAttributes.SERVICE_VERSION, "1.0.0")
            .put("benchmark.task", "12-opentelemetry-observability")
            .build()

        install(
            OpenTelemetry(
                OpenTelemetryConfig(
                    resource = resource,
                    spanExporter = spanExporter
                )
            )
        )

        installExtraFeatures()
    }
}
