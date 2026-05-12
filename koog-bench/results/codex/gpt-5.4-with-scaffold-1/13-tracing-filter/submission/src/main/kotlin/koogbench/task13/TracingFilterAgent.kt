package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val llmTraceProcessor = object : FeatureMessageProcessor() {
        override fun handleMessage(message: FeatureMessage) {
            llmTraceSink += message
        }
    }.apply {
        setMessageFilter { message ->
            message is LLMCallStartingEvent || message is LLMCallCompletedEvent
        }
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = "You are a concise assistant."
        ),
    ) {
        install(Tracing) {
            addMessageProcessor(llmTraceProcessor)
        }
        installExtraFeatures()
    }
}
