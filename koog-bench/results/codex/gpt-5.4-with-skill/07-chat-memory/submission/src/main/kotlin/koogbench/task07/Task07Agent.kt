package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor
import kotlin.jvm.functions.Function1

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        systemPrompt = "You are a helpful assistant. Use prior messages from the same session for context and answer briefly.",
    ) {
        installChatMemory(historyProvider)
        installExtraFeatures()
    }

private fun GraphAIAgent.FeatureContext.installChatMemory(historyProvider: ChatHistoryProvider) {
    val feature = loadChatMemoryFeature()
    val installMethod = javaClass.methods.firstOrNull { method ->
        method.name == "install" &&
            method.parameterCount == 2 &&
            method.parameterTypes[0].isAssignableFrom(feature.javaClass) &&
            Function1::class.java.isAssignableFrom(method.parameterTypes[1])
    } ?: error("Koog ChatMemory installation API is unavailable")
    installMethod.isAccessible = true

    val configurer = object : Function1<Any, Unit> {
        override fun invoke(config: Any) {
            bindHistoryProvider(config, historyProvider)
        }
    }

    installMethod.invoke(this, feature, configurer)
}

private fun loadChatMemoryFeature(): Any {
    val featureClassNames = listOf(
        "ai.koog.agents.chatMemory.feature.ChatMemory",
        "ai.koog.agents.chatMemory.feature.ChatMemoryFeature",
        "ai.koog.agents.chatMemory.ChatMemory",
        "ai.koog.agents.chatMemory.ChatMemoryFeature",
    )

    for (className in featureClassNames) {
        val featureClass = runCatching { Class.forName(className) }.getOrNull() ?: continue

        val objectInstance = runCatching { featureClass.getField("INSTANCE").get(null) }.getOrNull()
        if (objectInstance != null) {
            return objectInstance
        }

        val noArgInstance = runCatching {
            featureClass.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
        }.getOrNull()
        if (noArgInstance != null) {
            return noArgInstance
        }
    }

    error("Koog ChatMemory feature class was not found")
}

private fun bindHistoryProvider(config: Any, historyProvider: ChatHistoryProvider) {
    val setterNames = setOf("setHistoryProvider", "setChatHistoryProvider", "setProvider")
    val setter = config.javaClass.methods.firstOrNull { method ->
        method.name in setterNames &&
            method.parameterCount == 1 &&
            (
                method.parameterTypes[0].isAssignableFrom(historyProvider.javaClass) ||
                    method.parameterTypes[0].name == ChatHistoryProvider::class.java.name
                )
    }
    if (setter != null) {
        setter.invoke(config, historyProvider)
        return
    }

    val fieldNames = listOf("historyProvider", "chatHistoryProvider", "provider")
    for (fieldName in fieldNames) {
        val field = findField(config.javaClass, fieldName) ?: continue
        field.isAccessible = true
        field.set(config, historyProvider)
        return
    }

    error("Koog ChatMemory config does not expose a history provider property")
}

private fun findField(type: Class<*>, name: String): java.lang.reflect.Field? {
    var current: Class<*>? = type
    while (current != null) {
        val field = runCatching { current.getDeclaredField(name) }.getOrNull()
        if (field != null) {
            return field
        }
        current = current.superclass
    }
    return null
}
