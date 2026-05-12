package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import ai.koog.prompt.llm.LLMCapability
import ai.koog.prompt.llm.LLMProvider

private val defaultModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "gpt-4o-mini",
    capabilities = listOf(
        LLMCapability.Completion,
        LLMCapability.Temperature,
    ),
    contextLength = 128_000L,
    maxOutputTokens = 256L,
)

private fun resolveModel(executor: PromptExecutor): LLModel {
    val candidateGetterNames = listOf("getLlmModel", "getModel")

    for (getterName in candidateGetterNames) {
        val getter = executor.javaClass.methods.firstOrNull { method ->
            method.name == getterName && method.parameterCount == 0
        } ?: continue

        val value = getter.invoke(executor)
        if (value is LLModel) {
            return value
        }
    }

    return defaultModel
}

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent(
        promptExecutor = executor,
        llmModel = resolveModel(executor),
        strategy = chatAgentStrategy(),
        systemPrompt = "You are a concise helpful assistant.",
        installFeatures = {
            install(ChatMemory) {
                this.historyProvider = historyProvider
            }
            installExtraFeatures()
        },
    )
}
