package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.agents.features.tracing.writer.TraceFeatureMessage
import ai.koog.agents.features.tracing.writer.TraceFeatureMessageProcessor
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

private val mockTracingModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "mock-tracing-filter",
    capabilities = listOf(LLMCapability.Completion),
    contextLength = 4_096L,
    maxOutputTokens = 1_024L,
)

private class LlmOnlyTraceSink(
    private val sink: MutableList<FeatureMessage>,
) : TraceFeatureMessageProcessor {
    override suspend fun process(message: TraceFeatureMessage) {
        if (message.isLlmLifecycleEvent()) {
            sink += message
        }
    }

    private fun TraceFeatureMessage.isLlmLifecycleEvent(): Boolean {
        val marker = eventType.toString()
        return marker.contains("LLMCallStarting", ignoreCase = true) ||
            marker.contains("LLMCallCompleted", ignoreCase = true) ||
            marker.contains("LLM_CALL_STARTING", ignoreCase = true) ||
            marker.contains("LLM_CALL_COMPLETED", ignoreCase = true) ||
            marker.contains("llm call starting", ignoreCase = true) ||
            marker.contains("llm call completed", ignoreCase = true)
    }
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = mockTracingModel,
        strategy = singleRunStrategy(),
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(LlmOnlyTraceSink(llmTraceSink))
            }
            installExtraFeatures()
        },
    )
}
