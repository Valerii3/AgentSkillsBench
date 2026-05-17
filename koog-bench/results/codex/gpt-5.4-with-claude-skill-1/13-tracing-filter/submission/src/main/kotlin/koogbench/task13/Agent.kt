package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        maxIterations = 1,
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(LLMTraceSinkProcessor(llmTraceSink))
            }
            installExtraFeatures()
        },
    )
}

private class LLMTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    override val isOpen: StateFlow<Boolean> = MutableStateFlow(true)

    override suspend fun processMessage(message: FeatureMessage) {
        if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
            sink += message
        }
    }

    override suspend fun close() = Unit
}
