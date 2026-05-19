package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor {
    override suspend fun processMessage(message: FeatureMessage) {
        sink += message
    }

    override suspend fun close() {
        // No resources to release.
    }
}

private fun isLlmLifecycleEventName(name: String?): Boolean {
    if (name == null) return false
    return name == "LLMCallStartingEvent" ||
        name == "LLMCallCompletedEvent" ||
        name == "LLMCallStartEvent" ||
        name == "LLMCallEndEvent" ||
        name == "LLMCallStarting" ||
        name == "LLMCallCompleted" ||
        name == "LLMCallStarted"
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
        temperature = 0.0,
        maxIterations = 10,
    ) {
        installExtraFeatures()

        install(Tracing) {
            messageFilter = { event ->
                isLlmLifecycleEventName(event::class.simpleName)
            }
            addMessageProcessor(LlmTraceSinkProcessor(llmTraceSink))
        }
    }
