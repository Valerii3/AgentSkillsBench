package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.agents.features.tracing.feature.Tracing
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent<String, String>(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
    ) {
        install(Tracing) {
            addMessageProcessor { message ->
                if (message.shouldRecordLlmLifecycle()) {
                    llmTraceSink += message
                }
            }
        }

        installExtraFeatures()
    }

private fun FeatureMessage.shouldRecordLlmLifecycle(): Boolean {
    val eventType = reflectedEventTypeName()

    return "llm" in eventType &&
        "stream" !in eventType &&
        ("start" in eventType || "complete" in eventType)
}

private fun FeatureMessage.reflectedEventTypeName(): String {
    val eventType = runCatching {
        javaClass.methods
            .firstOrNull { it.name == "getEventType" && it.parameterCount == 0 }
            ?.invoke(this)
            ?.toString()
    }.getOrNull() ?: javaClass.simpleName

    return eventType.lowercase()
}
