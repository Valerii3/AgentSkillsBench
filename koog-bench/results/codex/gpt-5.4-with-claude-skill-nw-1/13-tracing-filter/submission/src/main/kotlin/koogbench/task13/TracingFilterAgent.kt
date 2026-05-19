package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = "You are a helpful assistant.",
            maxIterations = 5,
        ),
    ) {
        installTracingFilter(llmTraceSink)
        installExtraFeatures()
    }

private fun GraphAIAgent.FeatureContext.installTracingFilter(llmTraceSink: MutableList<FeatureMessage>) {
    val tracingFeature = loadTracingFeature() ?: return
    val installMethod = javaClass.methods.firstOrNull { method ->
        method.name == "install" &&
            method.parameterCount == 2 &&
            method.parameterTypes[0].isInstance(tracingFeature)
    } ?: javaClass.methods.firstOrNull { method ->
        method.name == "install" && method.parameterCount == 2
    } ?: return

    val configure: (Any) -> Unit = { config ->
        val callbackInstalled = configureTracingCallbacks(config, llmTraceSink)
        if (!callbackInstalled) {
            configureTracingSink(config, FilteringTraceSink(llmTraceSink))
        }
    }

    installMethod.invoke(this, tracingFeature, configure)
}

private fun loadTracingFeature(): Any? {
    val classNames = listOf(
        "ai.koog.agents.features.tracing.feature.Tracing",
        "ai.koog.agents.features.tracing.Tracing",
    )

    for (className in classNames) {
        val clazz = runCatching { Class.forName(className) }.getOrNull() ?: continue
        val singletonInstance = runCatching { clazz.getField("INSTANCE").get(null) }.getOrNull()
        if (singletonInstance != null) {
            return singletonInstance
        }

        val constructedInstance = runCatching { clazz.getDeclaredConstructor().newInstance() }.getOrNull()
        if (constructedInstance != null) {
            return constructedInstance
        }
    }

    return null
}

private fun configureTracingCallbacks(
    config: Any,
    llmTraceSink: MutableList<FeatureMessage>,
): Boolean {
    var configured = false

    config.javaClass.methods
        .filter { it.parameterCount == 1 }
        .forEach { method ->
            val name = method.name.lowercase()
            val parameterType = method.parameterTypes.single()

            when {
                parameterType.name == "kotlin.jvm.functions.Function1" &&
                    name.contains("filter") -> {
                    val installed = runCatching {
                        method.invoke(config, { message: Any? -> isTrackedLlmTrace(message) })
                    }.isSuccess
                    configured = configured || installed
                }

                parameterType.name == "kotlin.jvm.functions.Function1" &&
                    name.containsAny("message", "trace", "sink", "callback", "listener", "handler", "consumer") -> {
                    val installed = runCatching {
                        method.invoke(config, { message: Any? ->
                            if (message is FeatureMessage && isTrackedLlmTrace(message)) {
                                llmTraceSink += message
                            }
                            Unit
                        })
                    }.isSuccess
                    configured = configured || installed
                }
            }
        }

    return configured
}

private fun configureTracingSink(config: Any, sink: MutableList<FeatureMessage>) {
    config.javaClass.methods
        .filter { it.parameterCount == 1 }
        .filter { method ->
            val name = method.name.lowercase()
            val parameterType = method.parameterTypes.single()
            (MutableList::class.java.isAssignableFrom(parameterType) ||
                MutableCollection::class.java.isAssignableFrom(parameterType) ||
                List::class.java.isAssignableFrom(parameterType)) &&
                name.containsAny("sink", "trace", "message", "messages", "output", "collector")
        }
        .forEach { method ->
            runCatching { method.invoke(config, sink) }
        }
}

private fun isTrackedLlmTrace(message: Any?): Boolean {
    val featureMessage = message as? FeatureMessage ?: return false
    val qualifiedName = featureMessage::class.qualifiedName.orEmpty().lowercase()
    val simpleName = featureMessage::class.simpleName.orEmpty().lowercase()
    val signature = "$qualifiedName $simpleName"

    val isLlmMessage = signature.contains("llm")
    val isStart = signature.contains("starting") || signature.contains("started") || signature.contains("start")
    val isComplete =
        signature.contains("completed") || signature.contains("complete") || signature.contains("finished")
    val isNodeMessage = signature.contains("node")

    return isLlmMessage && !isNodeMessage && (isStart || isComplete)
}

private fun String.containsAny(vararg fragments: String): Boolean =
    fragments.any { contains(it) }

private class FilteringTraceSink(
    private val delegate: MutableList<FeatureMessage>,
) : AbstractMutableList<FeatureMessage>() {
    override val size: Int
        get() = delegate.size

    override fun get(index: Int): FeatureMessage = delegate[index]

    override fun add(index: Int, element: FeatureMessage) {
        if (isTrackedLlmTrace(element)) {
            delegate.add(index, element)
        }
    }

    override fun set(index: Int, element: FeatureMessage): FeatureMessage {
        val previous = delegate[index]
        if (isTrackedLlmTrace(element)) {
            delegate[index] = element
        }
        return previous
    }

    override fun removeAt(index: Int): FeatureMessage = delegate.removeAt(index)
}
