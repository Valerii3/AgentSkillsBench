package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.SdkTracerProvider
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val resource = Resource.create(
        Attributes.of(
            AttributeKey.stringKey("service.name"), "koog-bench-observability",
            AttributeKey.stringKey("service.version"), "1.0.0",
            AttributeKey.stringKey("benchmark.task"), "12-opentelemetry-observability",
        ),
    )

    val tracerProvider = SdkTracerProvider.builder()
        .addSpanProcessor(
            io.opentelemetry.sdk.trace.export.SimpleSpanProcessor.create(spanExporter),
        )
        .setResource(resource)
        .build()

    return GraphAIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("task12-observability") {
                user("{{input}}")
            },
            maxAgentIterations = 1,
        ),
    ) {
        installExtraFeatures()
        feature(
            ai.koog.agents.features.opentelemetry.feature.OpenTelemetry,
        ) {
            tracerProvider(tracerProvider)
        }
    }
}
