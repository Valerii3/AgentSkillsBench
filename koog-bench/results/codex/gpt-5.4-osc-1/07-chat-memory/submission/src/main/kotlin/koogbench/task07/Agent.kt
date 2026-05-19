package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): ai.koog.agents.core.agent.AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt =
            "You are a concise and helpful assistant. Reply naturally and keep each answer short.",
        temperature = 0.2,
        maxIterations = 10,
    ) {
        install(ChatMemory) {
            chatHistoryProvider = historyProvider
            windowSize(20)
        }

        installExtraFeatures()
    }
