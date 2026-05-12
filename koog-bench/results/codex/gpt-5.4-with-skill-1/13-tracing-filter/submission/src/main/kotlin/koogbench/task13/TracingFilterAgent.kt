package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.TraceFeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageProcessor
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private class LlmOnlyTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : TraceFeatureMessageProcessor {
    override suspend fun process(message: TraceFeatureMessage) {
        if (message.isLlmLifecycleMessage()) {
            sink += message
        }
    }
}

private fun TraceFeatureMessage.isLlmLifecycleMessage(): Boolean {
    val eventName = eventType.toString().lowercase()
    val isLlmEvent = "llm" in eventName
    val isLifecycleEvent = "start" in eventName || "complet" in eventName
    return isLlmEvent && isLifecycleEvent
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        maxIterations = 1,
    ) {
        install(Tracing) {
            addMessageProcessor(LlmOnlyTraceSinkProcessor(llmTraceSink))
        }
        installExtraFeatures()
    }
