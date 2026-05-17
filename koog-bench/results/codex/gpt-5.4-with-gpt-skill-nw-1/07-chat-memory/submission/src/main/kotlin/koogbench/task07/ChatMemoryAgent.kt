package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.ext.agent.chatAgentStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    GraphAIAgent(
        promptExecutor = executor,
        agentConfig = AIAgentConfig(
            prompt = prompt("task07-chat-memory") {
                system(
                    "You are a concise chat assistant. Use the current session's " +
                        "conversation history when replying and keep answers short."
                )
            },
            model = OpenAIModels.Chat.GPT4oMini,
            maxAgentIterations = 8,
        ),
        strategy = chatAgentStrategy(),
    ) {
        install(ChatMemory) {
            configureHistoryProvider(historyProvider)
        }
        installExtraFeatures()
    }

private fun Any.configureHistoryProvider(historyProvider: ChatHistoryProvider) {
    val providerType = ChatHistoryProvider::class.java
    val setterNames = listOf(
        "setHistoryProvider",
        "setChatHistoryProvider",
        "setProvider",
    )

    setterNames.forEach { methodName ->
        val method = javaClass.methods.firstOrNull { method ->
            method.name == methodName &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].isAssignableFrom(providerType)
        }
        if (method != null) {
            method.invoke(this, historyProvider)
            return
        }
    }

    val fallbackSetter = javaClass.methods.firstOrNull { method ->
        method.parameterCount == 1 && method.parameterTypes[0].isAssignableFrom(providerType)
    }
    if (fallbackSetter != null) {
        fallbackSetter.invoke(this, historyProvider)
        return
    }

    listOf("historyProvider", "chatHistoryProvider", "provider").forEach { fieldName ->
        runCatching {
            val field = javaClass.getDeclaredField(fieldName)
            if (field.type.isAssignableFrom(providerType)) {
                field.isAccessible = true
                field.set(this, historyProvider)
                return
            }
        }
    }

    error("Unable to configure ChatMemory with the provided ChatHistoryProvider.")
}
