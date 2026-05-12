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
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant.",
        maxIterations = 10,
    ) {
        installExtraFeatures()

        install(Tracing) {
            addMessageProcessor { message ->
                if (message.shouldRecordLlmTrace()) {
                    llmTraceSink.add(message)
                }
            }
        }
    }

private fun FeatureMessage.shouldRecordLlmTrace(): Boolean {
    val simpleName = this::class.simpleName.orEmpty()
    return simpleName.contains("LLM", ignoreCase = true) &&
        (simpleName.contains("Start", ignoreCase = true) ||
            simpleName.contains("Completed", ignoreCase = true) ||
            simpleName.contains("Complete", ignoreCase = true) ||
            simpleName.contains("End", ignoreCase = true) ||
            simpleName.contains("Finish", ignoreCase = true))
}
