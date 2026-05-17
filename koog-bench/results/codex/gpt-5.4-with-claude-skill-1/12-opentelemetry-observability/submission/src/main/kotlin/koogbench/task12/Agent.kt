package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = singleRunStrategy(),
        systemPrompt = "You are a helpful assistant.",
    ) {
        installExtraFeatures()

        install(OpenTelemetry) {
            setServiceInfo(
                serviceName = "koog-bench-observability",
                serviceVersion = "1.0.0",
            )
            addResourceAttributes(
                mapOf(
                    AttributeKey.stringKey("benchmark.task") to "12-opentelemetry-observability",
                ),
            )
            addSpanExporter(spanExporter)
        }
    }
