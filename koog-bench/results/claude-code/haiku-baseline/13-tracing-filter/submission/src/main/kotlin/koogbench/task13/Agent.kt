package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = GraphAIAgent(
        prompt = prompt("agent") { system("You are a helpful assistant.") },
        executor = executor,
    ) {
        tracing {
            onMessage { message ->
                if (isLlmTraceEvent(message)) {
                    llmTraceSink.add(message)
                }
            }
        }
        installExtraFeatures()
    }
    return agent
}

private fun isLlmTraceEvent(message: FeatureMessage): Boolean {
    val type = message.type
    return type.contains("llm", ignoreCase = true) &&
           (type.contains("starting", ignoreCase = true) ||
            type.contains("completed", ignoreCase = true))
}
