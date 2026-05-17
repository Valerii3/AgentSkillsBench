package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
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
): AIAgent<String, String> {
    val config = AIAgentConfig.withSystemPrompt(
        prompt = "Answer the user's message directly.",
        llm = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 3,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = singleRunStrategy(),
        installFeatures = {
            install(Tracing) {
                addMessageProcessor(LlmLifecycleTraceSinkProcessor(llmTraceSink))
            }
            installExtraFeatures()
        },
    )
}

private class LlmLifecycleTraceSinkProcessor(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    init {
        setMessageFilter(::isLlmLifecycleEvent)
    }

    override suspend fun processMessage(message: FeatureMessage) {
        sink += message
    }

    private fun isLlmLifecycleEvent(message: FeatureMessage): Boolean =
        message is LLMCallStartingEvent || message is LLMCallCompletedEvent
}
