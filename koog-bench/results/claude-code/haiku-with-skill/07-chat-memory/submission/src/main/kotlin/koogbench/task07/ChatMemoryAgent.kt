package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.chatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.build {
        config {
            prompt = prompt("chat-memory-agent") {
                system("You are a helpful assistant. Respond concisely and naturally to the user's message.")
            }
            executor = executor
        }

        features {
            chatMemory(historyProvider)
            installExtraFeatures()
        }

        graph {
            startNode = "respond"

            node("respond") {
                input(String::class)

                execute { input, context ->
                    val response = executor.execute(context.config.prompt, input)
                    response
                }

                output(String::class)
            }
        }
    }
}
