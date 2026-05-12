package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.agent.singleRunStrategy
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("task07-chat-memory") {
            system(
                "You are a concise chat assistant. " +
                    "Use the ongoing conversation context and answer briefly in natural language."
            )
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 4,
    )

    return AIAgent(
        promptExecutor = executor,
        agentConfig = config,
        strategy = singleRunStrategy(),
    ) {
        install(ChatMemory) {
            setHistoryProvider(this, historyProvider)
        }
        installExtraFeaturesUnsafely(this, installExtraFeatures)
    }
}

private fun setHistoryProvider(config: Any, historyProvider: ChatHistoryProvider) {
    val setterNames = listOf(
        "setHistoryProvider",
        "setChatHistoryProvider",
        "setProvider",
    )
    val propertyNames = listOf(
        "historyProvider",
        "chatHistoryProvider",
        "provider",
    )

    val setter = config.javaClass.methods.firstOrNull { method ->
        method.parameterCount == 1 &&
            setterNames.any(method.name::equals) &&
            method.parameterTypes[0].isAssignableFrom(historyProvider.javaClass)
    }
    if (setter != null) {
        setter.invoke(config, historyProvider)
        return
    }

    val field = generateSequence(config.javaClass) { it.superclass }
        .flatMap { it.declaredFields.asSequence() }
        .firstOrNull { field ->
            propertyNames.any(field.name::equals) &&
                field.type.isAssignableFrom(historyProvider.javaClass)
        }
    if (field != null) {
        field.isAccessible = true
        field.set(config, historyProvider)
        return
    }

    error(
        "Unable to configure ChatMemory with the provided ChatHistoryProvider on ${config.javaClass.name}"
    )
}

@Suppress("UNCHECKED_CAST")
private fun installExtraFeaturesUnsafely(
    context: Any,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    (installExtraFeatures as Any.() -> Unit).invoke(context)
}
