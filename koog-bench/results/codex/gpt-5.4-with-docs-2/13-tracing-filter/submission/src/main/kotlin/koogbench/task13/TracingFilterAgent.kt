package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.handler.AgentLifecycleEventType
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    override suspend fun processMessage(message: FeatureMessage) {
        if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
            sink += message
        }
    }

    override suspend fun close() = Unit
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
    ) {
        install(Tracing) {
            setEventFilter { context ->
                context.eventType is AgentLifecycleEventType.LLMCallStarting ||
                    context.eventType is AgentLifecycleEventType.LLMCallCompleted
            }
            addMessageProcessor(LlmTraceSinkProcessor(llmTraceSink))
        }

        installExtraFeatures()
    }
