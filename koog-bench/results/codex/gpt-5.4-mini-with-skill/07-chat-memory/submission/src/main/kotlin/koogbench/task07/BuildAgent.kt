package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        config = AIAgentConfig(
            prompt = prompt("chat-memory-agent") {
                system("You are a helpful assistant. Reply briefly and naturally.")
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 1,
        ),
        executor = executor,
    ) {
        install(ChatMemory(historyProvider))
        installExtraFeatures()
    }
