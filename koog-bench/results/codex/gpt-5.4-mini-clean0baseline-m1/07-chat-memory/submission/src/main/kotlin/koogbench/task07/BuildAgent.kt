package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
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
): AIAgent<String, String> {
    val config = AIAgentConfig(
        prompt = prompt("chat-memory-agent") {
            system("You are a concise assistant. Reply naturally and briefly.")
        },
        model = OpenAIModels.Chat.GPT4oMini,
        maxAgentIterations = 20,
    )

    return GraphAgentFactory.build(
        executor = executor,
        config = config,
        historyProvider = historyProvider,
        installExtraFeatures = installExtraFeatures,
    )
}

private object GraphAgentFactory {
    fun build(
        executor: PromptExecutor,
        config: AIAgentConfig,
        historyProvider: ChatHistoryProvider,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): AIAgent<String, String> {
        val graphAgentClass = GraphAIAgent::class.java
        val featureContextInstaller = featureContextInstaller(historyProvider, installExtraFeatures)

        val constructor = (graphAgentClass.constructors + graphAgentClass.declaredConstructors).firstOrNull { candidate ->
            val parameterTypes = candidate.parameterTypes
            when (parameterTypes.size) {
                3 -> matchesAgentSignature(parameterTypes) && parameterTypes.count { isKotlinFunction(it) } == 1
                2 -> matchesAgentSignature(parameterTypes)
                else -> false
            }
        }

        if (constructor != null) {
            constructor.isAccessible = true
            return when (constructor.parameterCount) {
                3 -> constructor.newInstance(
                    *buildArguments(constructor.parameterTypes, executor, config, featureContextInstaller)
                ) as AIAgent<String, String>
                2 -> {
                    val agent = constructor.newInstance(*buildArguments(constructor.parameterTypes, executor, config, null))
                    installFeatures(agent, featureContextInstaller)
                    @Suppress("UNCHECKED_CAST")
                    agent as AIAgent<String, String>
                }
                else -> error("Unsupported GraphAIAgent constructor shape")
            }
        }

        val factoryMethod = (graphAgentClass.methods + graphAgentClass.declaredMethods).firstOrNull { candidate ->
            candidate.name in setOf("invoke", "create", "build", "of") &&
                candidate.parameterTypes.size in setOf(2, 3) &&
                matchesAgentSignature(candidate.parameterTypes)
        }

        if (factoryMethod != null) {
            factoryMethod.isAccessible = true
            val result = when (factoryMethod.parameterCount) {
                3 -> factoryMethod.invoke(null, *buildArguments(factoryMethod.parameterTypes, executor, config, featureContextInstaller))
                2 -> {
                    val agent = factoryMethod.invoke(null, *buildArguments(factoryMethod.parameterTypes, executor, config, null))
                    installFeatures(agent, featureContextInstaller)
                    agent
                }
                else -> error("Unsupported GraphAIAgent factory shape")
            }
            @Suppress("UNCHECKED_CAST")
            return result as AIAgent<String, String>
        }

        error("Unable to construct GraphAIAgent with the available runtime API")
    }

    private fun featureContextInstaller(
        historyProvider: ChatHistoryProvider,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): (Any?) -> Unit = { context ->
        if (context != null) {
            installChatMemoryFeature(context, historyProvider)
            if (context is GraphAIAgent.FeatureContext) {
                installExtraFeatures.invoke(context)
            }
        }
    }

    private fun installFeatures(agent: Any, installer: (Any?) -> Unit) {
        val methods = agent.javaClass.methods + agent.javaClass.declaredMethods
        val target = methods.firstOrNull { method ->
            method.name in setOf("installFeatures", "configureFeatures", "withFeatures", "features") &&
                method.parameterTypes.size == 1 &&
                isKotlinFunction(method.parameterTypes[0])
        } ?: return

        target.isAccessible = true
        target.invoke(agent, installer)
    }

    private fun installChatMemoryFeature(context: Any, historyProvider: ChatHistoryProvider) {
        val feature = loadFeatureObject(
            "ai.koog.agents.chatMemory.feature.ChatMemory",
            "ai.koog.agents.chatMemory.feature.ChatMemoryFeature",
        ) ?: return

        val methods = context.javaClass.methods + context.javaClass.declaredMethods
        val installMethod = methods.firstOrNull { method ->
            method.name in setOf("install", "installFeature", "feature", "withFeature") &&
                method.parameterTypes.size == 2 &&
                acceptsFeature(method.parameterTypes[0], feature) &&
                isKotlinFunction(method.parameterTypes[1])
        } ?: return

        val configLambda: (Any?) -> Unit = { config ->
            if (config != null) {
                applyHistoryProvider(config, historyProvider)
            }
        }

        installMethod.isAccessible = true
        installMethod.invoke(context, feature, configLambda)
    }

    private fun applyHistoryProvider(config: Any, historyProvider: ChatHistoryProvider) {
        val configClass = config.javaClass

        val setters = listOf("setHistoryProvider", "setChatHistoryProvider")
        for (setterName in setters) {
            val setter = configClass.methods.firstOrNull { method ->
                method.name == setterName &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0].isAssignableFrom(historyProvider.javaClass)
            } ?: continue
            setter.isAccessible = true
            setter.invoke(config, historyProvider)
            return
        }

        val fields = listOf("historyProvider", "chatHistoryProvider")
        for (fieldName in fields) {
            try {
                val field = configClass.getDeclaredField(fieldName)
                field.isAccessible = true
                field.set(config, historyProvider)
                return
            } catch (_: NoSuchFieldException) {
                // Keep probing.
            }
        }
    }

    private fun loadFeatureObject(vararg classNames: String): Any? {
        for (className in classNames) {
            try {
                val clazz = Class.forName(className)
                clazz.fields.firstOrNull { it.name == "INSTANCE" }?.let { field ->
                    return field.get(null)
                }
                try {
                    val field = clazz.getDeclaredField("INSTANCE")
                    field.isAccessible = true
                    return field.get(null)
                } catch (_: NoSuchFieldException) {
                    val ctor = clazz.declaredConstructors.firstOrNull { it.parameterCount == 0 }
                    if (ctor != null) {
                        ctor.isAccessible = true
                        return ctor.newInstance()
                    }
                }
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }
        return null
    }

    private fun acceptsFeature(parameterType: Class<*>, feature: Any): Boolean =
        parameterType.isAssignableFrom(feature.javaClass)

    private fun matchesAgentSignature(parameterTypes: Array<Class<*>>): Boolean {
        val hasExecutor = parameterTypes.any { PromptExecutor::class.java.isAssignableFrom(it) || it.isAssignableFrom(PromptExecutor::class.java) }
        val hasConfig = parameterTypes.any { AIAgentConfig::class.java.isAssignableFrom(it) || it.isAssignableFrom(AIAgentConfig::class.java) }
        return hasExecutor && hasConfig
    }

    private fun buildArguments(
        parameterTypes: Array<Class<*>>,
        executor: PromptExecutor,
        config: AIAgentConfig,
        installer: Any?,
    ): Array<Any?> =
        parameterTypes.map { parameterType ->
            when {
                installer != null && isKotlinFunction(parameterType) -> installer
                parameterType.isAssignableFrom(executor.javaClass) || executor.javaClass.isAssignableFrom(parameterType) -> executor
                parameterType.isAssignableFrom(config.javaClass) || config.javaClass.isAssignableFrom(parameterType) -> config
                else -> error("Unsupported parameter type: ${parameterType.name}")
            }
        }.toTypedArray()

    private fun isKotlinFunction(type: Class<*>): Boolean =
        type.name.startsWith("kotlin.jvm.functions.Function")
}
