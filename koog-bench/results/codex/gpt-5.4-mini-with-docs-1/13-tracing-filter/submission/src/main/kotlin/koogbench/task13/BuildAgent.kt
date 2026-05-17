package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.feature.handler.AgentLifecycleEventType
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.agents.core.agent.GraphAIAgent

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
    ) {
        install(Tracing) {
            setEventFilter { context ->
                context.eventType is AgentLifecycleEventType.LLMCallStarting ||
                    context.eventType is AgentLifecycleEventType.LLMCallCompleted
            }
            addMessageProcessor(TraceSinkProcessor(llmTraceSink))
        }

        installExtraFeatures()
    }
}

private class TraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    override suspend fun processMessage(message: FeatureMessage) {
        if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
            sink.add(message)
        }
    }
}
