package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(LlmTraceSinkProcessor(llmTraceSink))
            }
            installExtraFeatures()
        },
    )

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    private val openState = MutableStateFlow(true)

    override val isOpen: StateFlow<Boolean> = openState.asStateFlow()

    init {
        setMessageFilter { message ->
            message is LLMCallStartingEvent || message is LLMCallCompletedEvent
        }
    }

    override suspend fun onMessage(message: FeatureMessage) {
        synchronized(sink) {
            sink.add(message)
        }
    }

    override suspend fun close() {
        openState.value = false
    }
}
