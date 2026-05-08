package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig.withSystemPrompt(
        prompt = "You are a helpful assistant.",
        id = "koog-bench-observability",
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
        strategy = singleRunStrategy(),
        installFeatures = {
            install(OpenTelemetry) {
                setServiceInfo("koog-bench-observability", "1.0.0")
                addSpanExporter(spanExporter)
                addResourceAttributes(
                    mapOf(
                        AttributeKey.stringKey("service.name") to "koog-bench-observability",
                        AttributeKey.stringKey("service.version") to "1.0.0",
                        AttributeKey.stringKey("benchmark.task") to "12-opentelemetry-observability",
                    ),
                )
            }

            installExtraFeatures()
        },
    )
}
