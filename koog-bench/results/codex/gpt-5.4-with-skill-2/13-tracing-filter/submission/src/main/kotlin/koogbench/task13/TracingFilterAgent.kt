package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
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
        systemPrompt = "You are a helpful assistant.",
    ) {
        install(Tracing) {
            addMessageProcessor(LlmLifecycleTraceSinkProcessor(llmTraceSink))
        }
        installExtraFeatures()
    }

private class LlmLifecycleTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : TraceFeatureMessageProcessor {
    override suspend fun process(message: TraceFeatureMessage) {
        if (message.isLlmLifecycleEvent()) {
            sink += message
        }
    }
}

private fun TraceFeatureMessage.isLlmLifecycleEvent(): Boolean {
    val normalizedEventType = eventType
        .toString()
        .filter(Char::isLetterOrDigit)
        .lowercase()

    return normalizedEventType == "llmcallstarting" ||
        normalizedEventType == "llmcallcompleted"
}
