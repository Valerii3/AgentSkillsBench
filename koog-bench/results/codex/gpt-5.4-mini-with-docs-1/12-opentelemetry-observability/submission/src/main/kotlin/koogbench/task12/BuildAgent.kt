package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("koogbench-task12") {
        val nodeSendInput by nodeLLMRequest()

        edge(nodeStart forwardTo nodeSendInput)
        edge(nodeSendInput forwardTo nodeFinish onAssistantMessage { true })
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = strategy,
    ) {
        install(OpenTelemetry) {
            setServiceInfo("koog-bench-observability", "1.0.0")
            addSpanProcessor { simpleSpanProcessor(spanExporter) }
            addResourceAttributes(
                mapOf(
                    "benchmark.task" to "12-opentelemetry-observability",
                )
            )
        }

        installExtraFeatures()
    }
}
