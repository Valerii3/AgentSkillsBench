package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val systemPrompt = """
        You are a helpful assistant. Respond naturally to user messages.
        Keep your responses concise and friendly.
    """.trimIndent()

    val agent = GraphAIAgent.builder<String, String>()
        .executor(executor)
        .prompt(prompt("chat-memory-agent") {
            system(systemPrompt)
        })
        .installFeature {
            ChatMemory(historyProvider)
        }
        .installFeature {
            installExtraFeatures()
        }
        .build()

    return agent
}
