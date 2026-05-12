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
        temperature = 0.0,
        maxIterations = 1,
    ) {
        install(Tracing) {
            addMessageProcessor { message ->
                if (message.isLlmLifecycleMessage()) {
                    llmTraceSink += message
                }
            }
        }

        installExtraFeatures()
    }

private fun FeatureMessage.isLlmLifecycleMessage(): Boolean {
    val simpleName = this::class.simpleName.orEmpty()
    val normalized = simpleName.lowercase()

    val isLlmMessage = normalized.contains("llm")
    val isStartMessage = normalized.contains("start")
    val isCompletionMessage =
        normalized.contains("complete") ||
            normalized.contains("finish") ||
            normalized.contains("end")

    return isLlmMessage && (isStartMessage || isCompletionMessage)
}
