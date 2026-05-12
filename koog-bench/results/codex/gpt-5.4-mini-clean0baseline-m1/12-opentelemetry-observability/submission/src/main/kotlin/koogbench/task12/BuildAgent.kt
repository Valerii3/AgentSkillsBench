package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val resource = Resource.create(
        Attributes.builder()
            .put(AttributeKey.stringKey("service.name"), "koog-bench-observability")
            .put(AttributeKey.stringKey("service.version"), "1.0.0")
            .put(AttributeKey.stringKey("benchmark.task"), "12-opentelemetry-observability")
            .build(),
    )

    return GraphAIAgent(
        config = AIAgentConfig(
            prompt = prompt("koog-bench-task12") {
                system("You are a helpful assistant.")
            },
            model = mockk<LLModel>(relaxed = true),
            maxAgentIterations = 20,
        ),
        executor = executor,
    ) {
        feature(OpenTelemetry) {
            this.spanExporter = spanExporter
            this.resource = resource
        }

        installExtraFeatures()
    }
}
