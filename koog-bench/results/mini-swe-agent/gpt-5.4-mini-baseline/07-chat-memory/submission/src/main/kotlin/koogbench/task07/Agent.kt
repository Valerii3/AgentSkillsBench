package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.buildAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.model.llm.LLModel
import ai.koog.prompt.model.openai.OpenAIModels

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return buildAIAgent(
        executor = executor,
        model = OpenAIModels.Chat.GPT4oMini as LLModel,
    ) {
        installExtraFeatures()
        install(ChatMemory) {
            this.historyProvider = historyProvider
        }
    }
}
