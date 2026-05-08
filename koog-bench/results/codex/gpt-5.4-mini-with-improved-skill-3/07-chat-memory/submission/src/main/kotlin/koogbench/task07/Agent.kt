package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

fun buildAgent(
    executor: ai.koog.prompt.executor.model.PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val fallbackModel = LLModel(
        provider = LLMProvider.Ollama,
        id = "koogbench-chat-memory",
        capabilities = listOf(LLMCapability.Completion, LLMCapability.Temperature),
        contextLength = 8192,
    )

    return AIAgent(
        executor = executor,
        llmModel = fallbackModel,
        systemPrompt = "You are a concise helpful assistant.",
        maxIterations = 1,
        installFeatures = {
            install(ChatMemory) {
                chatHistoryProvider = historyProvider
                windowSize(20)
            }
            installExtraFeatures()
        },
    )
}
