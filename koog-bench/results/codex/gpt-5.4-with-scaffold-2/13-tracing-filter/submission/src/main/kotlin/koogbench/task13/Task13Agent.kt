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
        maxIterations = 1,
    ) {
        installExtraFeatures()
        install(Tracing) {
            addMessageProcessor { message: FeatureMessage ->
                if (message.isLlmLifecycleTrace()) {
                    llmTraceSink += message
                }
            }
        }
    }

private fun FeatureMessage.isLlmLifecycleTrace(): Boolean {
    val typeName = javaClass.simpleName.lowercase()
    val mentionsLlm = "llm" in typeName
    val isStart = "start" in typeName
    val isComplete = "complete" in typeName || "finish" in typeName
    return mentionsLlm && (isStart || isComplete)
}
