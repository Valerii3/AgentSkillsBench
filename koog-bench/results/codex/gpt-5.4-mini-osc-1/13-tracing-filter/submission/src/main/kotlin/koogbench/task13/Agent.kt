package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val llmLifecycleEventNames = setOf(
    "LLMCallStartingEvent",
    "LLMCallCompletedEvent",
    "LLMCallStartEvent",
    "LLMCallEndEvent",
)

private class LlmLifecycleTraceProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor {
    override suspend fun processMessage(message: FeatureMessage) {
        if (message::class.simpleName in llmLifecycleEventNames) {
            sink.add(message)
        }
    }

    override suspend fun close() = Unit
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OpenAIModels.Chat.GPT4oMini,
    systemPrompt = "You are a helpful assistant.",
    temperature = 0.0,
    maxIterations = 10,
) {
    install(Tracing) {
        addMessageProcessor(LlmLifecycleTraceProcessor(llmTraceSink))
    }

    installExtraFeatures()
}
