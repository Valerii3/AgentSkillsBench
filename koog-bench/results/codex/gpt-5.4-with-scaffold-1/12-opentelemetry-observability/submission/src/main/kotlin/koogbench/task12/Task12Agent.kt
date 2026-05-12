package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

private const val ServiceName = "koog-bench-observability"
private const val ServiceVersion = "1.0.0"
private const val BenchmarkTask = "12-opentelemetry-observability"

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("task-12-opentelemetry") {
            system("Answer the user's request directly.")
        },
        model = resolveModel(executor),
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = agentConfig,
    ) {
        install(OpenTelemetry) {
            setServiceInfo(ServiceName, ServiceVersion)
            addSpanExporter(spanExporter)
            addResourceAttributes(
                mapOf(
                    AttributeKey.stringKey("service.name") to ServiceName,
                    AttributeKey.stringKey("service.version") to ServiceVersion,
                    AttributeKey.stringKey("benchmark.task") to BenchmarkTask,
                )
            )
        }

        installExtraFeatures()
    }
}

private fun resolveModel(executor: PromptExecutor): LLModel =
    runCatching { executor.models().firstOrNull() }
        .getOrNull()
        ?: OpenAIModels.Chat.GPT4oMini
