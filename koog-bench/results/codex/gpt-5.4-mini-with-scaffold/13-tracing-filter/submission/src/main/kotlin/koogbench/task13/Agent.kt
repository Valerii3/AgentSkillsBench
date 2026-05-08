package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    private val openState = MutableStateFlow(true)

    override val isOpen: StateFlow<Boolean>
        get() = openState

    override suspend fun initialize() {
        openState.value = true
    }

    override suspend fun processMessage(message: FeatureMessage) {
        sink.add(message)
    }

    override suspend fun close() {
        openState.value = false
    }
}

fun buildAgent(
    executor: ai.koog.prompt.executor.model.PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val traceSinkProcessor = LlmTraceSinkProcessor(llmTraceSink).apply {
        setMessageFilter { message ->
            message is LLMCallStartingEvent || message is LLMCallCompletedEvent
        }
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = LLModel(
            provider = LLMProvider.OpenAI,
            id = "mock",
        ),
        systemPrompt = "You are a helpful assistant.",
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(traceSinkProcessor)
            }
            installExtraFeatures()
        },
    )
}
