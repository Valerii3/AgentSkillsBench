package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.chatMemory.feature.ChatMemory
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

private const val SYSTEM_PROMPT =
    "You are a concise chat assistant. Use the current session history and reply briefly."

@Suppress("UNCHECKED_CAST")
fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val config = benchAgentConfigWithRealModel(SYSTEM_PROMPT)
    val features: GraphAIAgent.FeatureContext.() -> Unit = {
        installChatMemoryReflectively(this, historyProvider)
        installExtraFeatures()
    }

    return createGraphAgent(executor, config, features) as AIAgent<String, String>
}

private fun createGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    tryConstructors(executor, config, features)?.let { return it }
    tryStaticFactories(executor, config, features)?.let { return it }
    tryCompanionFactories(executor, config, features)?.let { return it }

    error("Unable to construct GraphAIAgent with the available Koog runtime API")
}

private fun tryConstructors(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    for (constructor in GraphAIAgent::class.java.declaredConstructors.sortedBy { it.parameterCount }) {
        if (constructor.isSynthetic) continue
        val args = buildArguments(constructor.parameterTypes.toList(), executor, config, features) ?: continue
        constructor.isAccessible = true
        runCatching { constructor.newInstance(*args) }.getOrNull()?.let { return it }
    }
    return null
}

private fun tryStaticFactories(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    for (method in GraphAIAgent::class.java.declaredMethods.sortedBy { it.parameterCount }) {
        if (!Modifier.isStatic(method.modifiers)) continue
        if (!returnsAgent(method)) continue
        val args = buildArguments(method.parameterTypes.toList(), executor, config, features) ?: continue
        method.isAccessible = true
        runCatching { method.invoke(null, *args) }.getOrNull()?.let { return it }
    }
    return null
}

private fun tryCompanionFactories(
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val companionField = runCatching { GraphAIAgent::class.java.getDeclaredField("Companion") }.getOrNull() ?: return null
    companionField.isAccessible = true
    val companion = runCatching { companionField.get(null) }.getOrNull() ?: return null

    for (method in companion.javaClass.declaredMethods.sortedBy { it.parameterCount }) {
        if (!returnsAgent(method)) continue
        val args = buildArguments(method.parameterTypes.toList(), executor, config, features) ?: continue
        method.isAccessible = true
        runCatching { method.invoke(companion, *args) }.getOrNull()?.let { return it }
    }
    return null
}

private fun returnsAgent(method: Method): Boolean =
    AIAgent::class.java.isAssignableFrom(method.returnType) ||
        GraphAIAgent::class.java.isAssignableFrom(method.returnType)

private fun buildArguments(
    parameterTypes: List<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    features: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val args = mutableListOf<Any?>()

    for (parameterType in parameterTypes) {
        val argument = when {
            PromptExecutor::class.java.isAssignableFrom(parameterType) -> executor
            AIAgentConfig::class.java.isAssignableFrom(parameterType) -> config
            Function1::class.java.isAssignableFrom(parameterType) -> features
            parameterType == String::class.java -> "task07-chat-memory"
            parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
            parameterType == Int::class.javaPrimitiveType || parameterType == Int::class.javaObjectType -> 0
            else -> return null
        }
        args += argument
    }

    return args.toTypedArray()
}

private fun installChatMemoryReflectively(
    context: GraphAIAgent.FeatureContext,
    historyProvider: ChatHistoryProvider,
) {
    val featureArgumentCandidates = listOfNotNull(
        objectInstance(ChatMemory::class.java),
        ChatMemory::class.java,
        ChatMemory::class,
    )

    for (method in context.javaClass.methods.filter { it.name == "install" }.sortedBy { it.parameterCount }) {
        val installed = when (method.parameterCount) {
            1 -> tryInstallWithOneParameter(context, method, featureArgumentCandidates)
            2 -> tryInstallWithTwoParameters(context, method, featureArgumentCandidates, historyProvider)
            else -> false
        }
        if (installed) return
    }

    error("Unable to install ChatMemory with the available Koog runtime API")
}

private fun tryInstallWithOneParameter(
    context: Any,
    method: Method,
    featureArgumentCandidates: List<Any>,
): Boolean {
    for (feature in featureArgumentCandidates) {
        if (!isCompatibleParameter(method.parameterTypes[0], feature)) continue
        method.isAccessible = true
        if (runCatching { method.invoke(context, feature) }.isSuccess) return true
    }
    return false
}

private fun tryInstallWithTwoParameters(
    context: Any,
    method: Method,
    featureArgumentCandidates: List<Any>,
    historyProvider: ChatHistoryProvider,
): Boolean {
    val configurer: (Any?) -> Unit = { config -> configureChatMemory(config, historyProvider) }

    for (feature in featureArgumentCandidates) {
        if (!isCompatibleParameter(method.parameterTypes[0], feature)) continue
        if (!Function1::class.java.isAssignableFrom(method.parameterTypes[1])) continue
        method.isAccessible = true
        if (runCatching { method.invoke(context, feature, configurer) }.isSuccess) return true
    }
    return false
}

private fun isCompatibleParameter(parameterType: Class<*>, argument: Any): Boolean =
    when (argument) {
        is Class<*> -> parameterType.isAssignableFrom(Class::class.java) || parameterType.isAssignableFrom(argument)
        else -> parameterType.isInstance(argument)
    }

private fun configureChatMemory(config: Any?, historyProvider: ChatHistoryProvider) {
    if (config == null) return

    if (invokeSetter(config, "setHistoryProvider", historyProvider)) return
    if (invokeSetter(config, "setProvider", historyProvider)) return
    if (invokeSetter(config, "setChatHistoryProvider", historyProvider)) return
    if (writeField(config, "historyProvider", historyProvider)) return
    if (writeField(config, "provider", historyProvider)) return
    if (writeField(config, "chatHistoryProvider", historyProvider)) return

    error("Unable to configure ChatMemory history provider")
}

private fun invokeSetter(target: Any, methodName: String, argument: Any): Boolean {
    val method = target.javaClass.methods.firstOrNull { candidate ->
        candidate.name == methodName &&
            candidate.parameterCount == 1 &&
            candidate.parameterTypes[0].isAssignableFrom(argument.javaClass)
    } ?: return false

    method.isAccessible = true
    return runCatching { method.invoke(target, argument) }.isSuccess
}

private fun writeField(target: Any, fieldName: String, argument: Any): Boolean {
    val field = findField(target.javaClass, fieldName) ?: return false
    if (!field.type.isAssignableFrom(argument.javaClass)) return false
    field.isAccessible = true
    return runCatching { field.set(target, argument) }.isSuccess
}

private fun findField(type: Class<*>, fieldName: String): Field? {
    var current: Class<*>? = type
    while (current != null) {
        current.declaredFields.firstOrNull { it.name == fieldName }?.let { return it }
        current = current.superclass
    }
    return null
}

private fun objectInstance(type: Class<*>): Any? {
    val instanceField = runCatching { type.getDeclaredField("INSTANCE") }.getOrNull() ?: return null
    instanceField.isAccessible = true
    return runCatching { instanceField.get(null) }.getOrNull()
}
