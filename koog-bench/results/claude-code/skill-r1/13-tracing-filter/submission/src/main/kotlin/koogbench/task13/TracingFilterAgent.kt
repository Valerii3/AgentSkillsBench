package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.builder<String, String>()
        .executor(executor)
        .features { context ->
            // Filter and collect only LLM trace events
            context.tracing { message ->
                val type = message.type
                if (type != null && type.contains("llm", ignoreCase = true) &&
                    (type.contains("start", ignoreCase = true) ||
                     type.contains("complete", ignoreCase = true) ||
                     type.contains("completion", ignoreCase = true))) {
                    llmTraceSink.add(message)
                }
            }
            // Install extra features from caller
            installExtraFeatures()
        }
        .build { input ->
            executor.execute(input).result ?: input
        }
}

