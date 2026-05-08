package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLMProvider
import ai.koog.prompt.llm.LLModel

private val defaultModel = LLModel(
    provider = LLMProvider.OpenAI,
    id = "koogbench-chat-memory",
    capabilities = emptyList(),
    contextLength = 8_192L,
)

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = defaultModel,
        systemPrompt = "You are a helpful assistant. Keep replies short and natural.",
    ) {
        installExtraFeatures()
        install(ChatMemory) {
            this.historyProvider = historyProvider
        }
    }
