package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.api.common.Attributes
import io.opentelemetry.sdk.resources.Resource
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    return AIAgent(
        executor = executor,
        config = AIAgentConfig(
            prompt = prompt("task12-observability") {
                system("You are a helpful assistant.")
            },
            model = OpenAIModels.Chat.GPT4oMini,
        ),
    ) {
        feature(
            OpenTelemetry {
                serviceName = "koog-bench-observability"
                serviceVersion = "1.0.0"
                resource = Resource.getDefault().merge(
                    Resource.create(
                        Attributes.of(
                            AttributeKey.stringKey("benchmark.task"),
                            "12-opentelemetry-observability",
                        )
                    )
                )
                spanProcessor(spanExporter)
            }
        )
        installExtraFeatures()
    }
}
