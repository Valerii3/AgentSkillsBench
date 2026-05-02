package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

private val observabilityStrategy = strategy<String, String>("observability") {
    val request by nodeLLMRequest("request")

    edge(nodeStart forwardTo request)
    edge((request forwardTo nodeFinish) onAssistantMessage { true })
}

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent.builder()
    .promptExecutor(executor)
    .llmModel(OpenAIModels.Chat.GPT4oMini)
    .systemPrompt("Reply with the assistant response without altering it.")
    .graphStrategy(observabilityStrategy)
    .install {
        install(OpenTelemetry) {
            setServiceInfo("koog-bench-observability", "1.0.0")
            addSpanExporter(spanExporter)
            addResourceAttributes(
                mapOf(
                    AttributeKey.stringKey("benchmark.task") to "12-opentelemetry-observability",
                ),
            )
        }
        installExtraFeatures()
    }
    .build()
