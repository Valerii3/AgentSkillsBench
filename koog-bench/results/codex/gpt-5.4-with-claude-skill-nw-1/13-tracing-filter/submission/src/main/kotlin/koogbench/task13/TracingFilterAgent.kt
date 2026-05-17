package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.AIAgentService
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import kotlinx.coroutines.runBlocking
import koogbench.benchAgentConfigWithRealModel

private val llmTraceEventNames = setOf(
    "LLMCallStartingEvent",
    "LLMCallCompletedEvent",
)

private class LlmTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    protected override suspend fun processMessage(message: FeatureMessage) {
        sink += message
    }
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val llmTraceProcessor = LlmTraceSinkProcessor(llmTraceSink).apply {
        setMessageFilter { message -> message::class.simpleName in llmTraceEventNames }
    }

    return runBlocking {
        AIAgentService(
            promptExecutor = executor,
            agentConfig = benchAgentConfigWithRealModel(systemPrompt = ""),
            installFeatures = {
                install(Tracing) {
                    addMessageProcessor(llmTraceProcessor)
                }
                installExtraFeatures()
            },
        ).createAgent()
    }
}
