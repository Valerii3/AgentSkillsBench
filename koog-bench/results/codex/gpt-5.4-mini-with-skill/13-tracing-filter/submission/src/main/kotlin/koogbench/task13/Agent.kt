package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.chatAgentStrategy
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessage
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageProcessor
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
        strategy = chatAgentStrategy(),
        systemPrompt = "You are a helpful assistant.",
    ) {
        install(Tracing) {
            addMessageProcessor(LlmTraceSinkProcessor(llmTraceSink))
        }

        installExtraFeatures()
    }

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : TraceFeatureMessageProcessor {
    override suspend fun process(message: TraceFeatureMessage) {
        if (message.eventType.isLlmCallLifecycleEvent()) {
            sink += message
        }
    }

    private fun Any.isLlmCallLifecycleEvent(): Boolean {
        val eventTypeText = toString()
        return eventTypeText.contains("LLM", ignoreCase = true) &&
            eventTypeText.contains("Call", ignoreCase = true) &&
            (
                eventTypeText.contains("Starting", ignoreCase = true) ||
                    eventTypeText.contains("Completed", ignoreCase = true)
                )
    }
}
