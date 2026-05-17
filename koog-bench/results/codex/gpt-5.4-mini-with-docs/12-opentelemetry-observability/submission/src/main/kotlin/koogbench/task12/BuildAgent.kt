package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        installFeatures = {
            install(OpenTelemetry) {
                setServiceInfo("koog-bench-observability", "1.0.0")
                addResourceAttributes(
                    mapOf(
                        "benchmark.task" to "12-opentelemetry-observability",
                    ),
                )
                addSpanExporter(spanExporter)
            }

            installExtraFeatures()
        },
    )
