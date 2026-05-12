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
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a concise assistant. Use the session history and reply briefly.",
        temperature = 0.2,
        maxIterations = 10,
    ) {
        install(ChatMemory) {
            configureChatHistoryProvider(this, historyProvider)
            configureWindowSize(this, 20)
        }
        installExtraFeatures()
    }

private fun configureChatHistoryProvider(config: Any, historyProvider: ChatHistoryProvider) {
    if (invokeSetter(config, listOf("historyProvider", "chatHistoryProvider", "provider"), historyProvider)) {
        return
    }
    if (setField(config, listOf("historyProvider", "chatHistoryProvider", "provider"), historyProvider)) {
        return
    }
    error("Unable to configure ChatMemory history provider on ${config.javaClass.name}.")
}

private fun configureWindowSize(config: Any, windowSize: Int) {
    invokeSetter(config, listOf("windowSize", "maxMessages", "historyWindowSize"), windowSize)
}

private fun invokeSetter(target: Any, names: List<String>, value: Any): Boolean {
    val candidates = target.javaClass.methods
        .filter { method ->
            method.parameterCount == 1 &&
                method.name in names &&
                acceptsValue(method.parameterTypes.single(), value)
        }

    val method = candidates.firstOrNull() ?: return false
    method.isAccessible = true
    method.invoke(target, value)
    return true
}

private fun setField(target: Any, names: List<String>, value: Any): Boolean {
    val field = runCatching {
        generateSequence(target.javaClass) { it.superclass }
            .flatMap { it.declaredFields.asSequence() }
            .firstOrNull { it.name in names && acceptsValue(it.type, value) }
    }.getOrNull() ?: return false

    field.isAccessible = true
    field.set(target, value)
    return true
}

private fun acceptsValue(type: Class<*>, value: Any): Boolean {
    if (type.isAssignableFrom(value.javaClass)) {
        return true
    }

    return when (type) {
        java.lang.Integer.TYPE -> value is Int
        java.lang.Long.TYPE -> value is Long
        java.lang.Boolean.TYPE -> value is Boolean
        java.lang.Double.TYPE -> value is Double
        java.lang.Float.TYPE -> value is Float
        java.lang.Short.TYPE -> value is Short
        java.lang.Byte.TYPE -> value is Byte
        java.lang.Character.TYPE -> value is Char
        else -> false
    }
}
