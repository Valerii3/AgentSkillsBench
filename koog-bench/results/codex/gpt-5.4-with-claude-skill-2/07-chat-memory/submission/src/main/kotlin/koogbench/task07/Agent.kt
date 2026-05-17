package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig.withSystemPrompt(
            prompt = "You are a concise assistant.",
            llm = OpenAIModels.Chat.GPT4oMini,
        ),
        installFeatures = {
            install(ChatMemory) {
                chatHistoryProvider = historyProvider
            }
            installExtraFeatures()
        },
    )
