package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMProvider
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

private val benchmarkModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "koog-bench-observability-model",
)

private val resourceAttributes: Map<AttributeKey<String>, String> = mapOf(
    AttributeKey.stringKey("service.name") to "koog-bench-observability",
    AttributeKey.stringKey("service.version") to "1.0.0",
    AttributeKey.stringKey("benchmark.task") to "12-opentelemetry-observability",
)

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("koog-bench-task-12") {
            system("You are a helpful assistant.")
        },
        model = benchmarkModel,
        maxAgentIterations = 8,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        installFeatures = {
            install(OpenTelemetry) {
                addSpanExporter(spanExporter)
                addResourceAttributes(resourceAttributes)
            }
            installExtraFeatures()
        },
    ).createAgentBlocking()
}
