package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.tracing.TracingFeature
import ai.koog.agents.core.feature.tracing.event.LLMCallCompletedEvent
import ai.koog.agents.core.feature.tracing.event.LLMCallStartingEvent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.llm.openai.OpenAIModels

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        executor = executor,
        model = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        config = AIAgentConfig(),
    ) {
        installExtraFeatures()

        feature(TracingFeature) {
            onEvent { event ->
                if (event is LLMCallStartingEvent || event is LLMCallCompletedEvent) {
                    @Suppress("UNCHECKED_CAST")
                    llmTraceSink.add(event as FeatureMessage)
                }
            }
        }
    }
}
