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

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        maxIterations = 1,
    ) {
        install(Tracing.Feature) {
            addMessageProcessor(LLMTraceSinkProcessor(llmTraceSink))
        }
        installExtraFeatures()
    }

private class LLMTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {

    init {
        setMessageFilter(::isLlmLifecycleMessage)
    }

    override fun handleMessage(message: FeatureMessage) {
        synchronized(sink) {
            sink += message
        }
    }
}

private fun isLlmLifecycleMessage(message: FeatureMessage): Boolean =
    message is LLMCallStartingEvent || message is LLMCallCompletedEvent
