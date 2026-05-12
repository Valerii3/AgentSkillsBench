package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.mockk.mockk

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

    return GraphAIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("koog-bench-observability") {
                system("koog-bench-observability")
            },
            model = mockk<LLModel>(relaxed = true),
        ),
    ) {
        install(OpenTelemetry) {
            this.spanExporter = spanExporter
            this.resource = resource
        }
        installExtraFeatures()
    }
}
