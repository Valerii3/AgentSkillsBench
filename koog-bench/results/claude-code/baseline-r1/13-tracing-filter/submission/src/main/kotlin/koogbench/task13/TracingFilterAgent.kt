package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.build("tracing-filter-agent") {
        prompt {
            system("You are a helpful assistant.")
        }

        promptExecutor(executor)

        features {
            install(Tracing) {
                onMessage { message ->
                    val eventStr = message.event.toString()
                    // Filter for LLM call lifecycle events
                    if ((eventStr.contains("LLMCallStarting") || eventStr.contains("LLMCallCompleted")) ||
                        (eventStr.contains("LLM") &&
                         (eventStr.contains("Starting") || eventStr.contains("Completed")))) {
                        llmTraceSink.add(message)
                    }
                }
            }

            installExtraFeatures()
        }
    }
}
