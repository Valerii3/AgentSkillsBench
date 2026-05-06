package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter
import io.opentelemetry.sdk.trace.samplers.Sampler

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        executor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        systemPrompt = "You are a helpful assistant.",
        installFeatures = {
            installExtraFeatures()
            install(OpenTelemetry) {
                setServiceInfo("koog-bench-observability", "1.0.0")
                addSpanExporter(spanExporter)
                addResourceAttributes(
                    mapOf(
                        AttributeKey.stringKey("benchmark.task") to "12-opentelemetry-observability",
                    ),
                )
                setSampler(Sampler.alwaysOn())
            }
        },
    )
