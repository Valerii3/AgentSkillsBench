package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.agent.config.withSystemPrompt
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.agents.core.agent.ToolRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val traceProcessor = object : FeatureMessageProcessor() {
        private val openState = MutableStateFlow(true)

        override val isOpen: StateFlow<Boolean> = openState

        init {
            messageFilter = { message ->
                message is LLMCallStartingEvent || message is LLMCallCompletedEvent
            }
        }

        override suspend fun onMessage(message: FeatureMessage) {
            if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
                llmTraceSink.add(message)
            }
        }

        override suspend fun close() {
            openState.value = false
        }
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = singleRunStrategy(),
        agentConfig = withSystemPrompt("You are a helpful assistant."),
        toolRegistry = ToolRegistry.EMPTY,
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(traceProcessor)
            }
            installExtraFeatures()
        },
    )
}
