package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.model.OpenAIModels

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
    ) {
        install(Tracing) {
            messageFilter = { message ->
                message is LLMCallStartingEvent || message is LLMCallCompletedEvent
            }
            addMessageProcessor(ListTraceProcessor(llmTraceSink))
        }

        installExtraFeatures()
    }

private class ListTraceProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    override suspend fun processMessage(message: FeatureMessage) {
        sink.add(message)
    }

    override suspend fun close() = Unit
}
