package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessage
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageProcessor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

private class LlmCallTraceSink(
    private val sink: MutableList<FeatureMessage>,
) : TraceFeatureMessageProcessor {
    override suspend fun process(message: TraceFeatureMessage) {
        val eventType = message.eventType.toString()
        val normalizedEventType = buildString(eventType.length) {
            for (character in eventType) {
                if (character.isLetter()) {
                    append(character.lowercaseChar())
                }
            }
        }
        val isLlmCallEvent =
            normalizedEventType == "llmcallstarting" ||
                normalizedEventType == "llmcallcompleted" ||
                normalizedEventType.contains("llmcallstarting") ||
                normalizedEventType.contains("llmcallcompleted")

        if (isLlmCallEvent) {
            sink.add(message)
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4o,
        strategy = singleRunStrategy(),
    ) {
        install(Tracing) {
            addMessageProcessor(LlmCallTraceSink(llmTraceSink))
        }

        installExtraFeatures()
    }
}
