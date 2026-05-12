package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = mockk<LLModel>(relaxed = true),
        systemPrompt = "You are a helpful assistant. Reply briefly.",
        temperature = 0.2,
        maxIterations = 3,
    ) {
        install(ChatMemory) {
            this.historyProvider = historyProvider
        }
        installExtraFeatures()
    }
