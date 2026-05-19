package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.feature.TracingConfig
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>(executor)
        .withDefaultSystemPrompt("You are a helpful assistant.")
        .installFeatures {
            install(Tracing()) {
                onMessage { message ->
                    // Only record LLM-related trace events (start and completion)
                    if (isLlmEvent(message)) {
                        llmTraceSink.add(message)
                    }
                }
            }
            installExtraFeatures()
        }
        .build()
}

private fun isLlmEvent(message: FeatureMessage): Boolean {
    val type = message.type.lowercase()
    // Match LLM call starting and completion events
    // Exclude node/tool/agent lifecycle events
    return (type.contains("llm") || type.contains("model")) &&
           (type.contains("starting") || type.contains("start") ||
            type.contains("completed") || type.contains("completion") ||
            type.contains("done"))
}
