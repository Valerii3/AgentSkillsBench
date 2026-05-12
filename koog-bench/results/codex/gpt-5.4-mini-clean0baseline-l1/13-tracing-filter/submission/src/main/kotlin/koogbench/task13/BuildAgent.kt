package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        config = AIAgentConfig(
            prompt = prompt("task13-tracing-filter") {
                system("Return the assistant response unchanged.")
            },
            executor = executor,
        ),
    ) {
        installExtraFeatures()

        feature(Tracing) {
            onMessage { message ->
                if (message is FeatureMessage && message.toString().contains("llm", ignoreCase = true)) {
                    llmTraceSink += message
                }
            }
        }
    }
