package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    class LlmTraceSinkProcessor : FeatureMessageProcessor() {
        override suspend fun processMessage(message: FeatureMessage) {
            if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
                llmTraceSink.add(message)
            }
        }
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = singleRunStrategy(),
        llmModel = OpenAIModels.Chat.GPT4o,
    ) {
        install(Tracing) {
            addMessageProcessor(LlmTraceSinkProcessor())
        }
        installExtraFeatures()
    }
}
