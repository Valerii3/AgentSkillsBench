package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.nodeLLMRequest
import ai.koog.agents.core.dsl.extension.onAssistantMessage
import ai.koog.agents.core.feature.handler.AgentLifecycleEventType
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.core.feature.message.FeatureMessageProcessor
import ai.koog.agents.core.feature.model.events.LLMCallCompletedEvent
import ai.koog.agents.core.feature.model.events.LLMCallStartingEvent
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

private val traceFilterStrategy = strategy<String, String>("trace_filter") {
    val request by nodeLLMRequest("request")

    edge(nodeStart forwardTo request)
    edge((request forwardTo nodeFinish) onAssistantMessage { true })
}

private class LlmOnlyTraceSink(
    private val sink: MutableList<FeatureMessage>,
) : FeatureMessageProcessor() {
    override fun handleMessage(message: FeatureMessage) {
        if (message is LLMCallStartingEvent || message is LLMCallCompletedEvent) {
            sink.add(message)
        }
    }
}

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent.builder()
    .promptExecutor(executor)
    .llmModel(OpenAIModels.Chat.GPT4oMini)
    .systemPrompt("Reply with the assistant response without altering it.")
    .graphStrategy(traceFilterStrategy)
    .install {
        install(Tracing) {
            setEventFilter { context ->
                when (context.eventType) {
                    AgentLifecycleEventType.LLMCallStarting,
                    AgentLifecycleEventType.LLMCallCompleted -> true
                    else -> false
                }
            }
            addMessageProcessor(LlmOnlyTraceSink(llmTraceSink))
        }
        installExtraFeatures()
    }
    .build()
