package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.OpenAILLMProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

private val mockModel = LLModel(
    provider = OpenAILLMProvider,
    id = "mock-tracing-filter-model",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Temperature,
    ),
)

private fun isLlmTraceEvent(message: FeatureMessage): Boolean {
    return message is LLMCallStartingEvent || message is LLMCallCompletedEvent
}

private class SinkTraceProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    private val openState = MutableStateFlow(true)

    override val isOpen: StateFlow<Boolean> = openState

    init {
        setMessageFilter(::isLlmTraceEvent)
    }

    override suspend fun onMessage(message: FeatureMessage) {
        if (messageFilter(message)) {
            sink.add(message)
        }
    }

    override suspend fun close() {
        openState.value = false
    }
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(executor, mockModel) {
        install(Tracing) {
            addMessageProcessor(SinkTraceProcessor(llmTraceSink))
        }

        this.installExtraFeatures()
    }
}
