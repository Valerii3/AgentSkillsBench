package koogbench.task12

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.tools.ToolRegistry
import ai.koog.agents.features.opentelemetry.feature.OpenTelemetry
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import io.opentelemetry.api.common.AttributeKey
import io.opentelemetry.sdk.trace.export.SpanExporter

fun buildAgent(
    executor: PromptExecutor,
    spanExporter: SpanExporter,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentConfig = AIAgentConfig(
        prompt = prompt("task-12-observability") {
            system("You are a concise assistant.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
    )

    return AIAgentService(
        promptExecutor = executor,
        agentConfig = agentConfig,
        installFeatures = {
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
            installExtraFeatures()
        },
    ).createManagedAgent(
        additionalToolRegistry = ToolRegistry.EMPTY,
        agentConfig = agentConfig,
    )
}
