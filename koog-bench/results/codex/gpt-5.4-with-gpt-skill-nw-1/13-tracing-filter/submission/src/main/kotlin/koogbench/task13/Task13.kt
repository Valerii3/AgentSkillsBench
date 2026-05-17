package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor

private val tracingClassNames = listOf(
    "ai.koog.agents.features.tracing.Tracing",
    "ai.koog.agents.features.Tracing",
    "ai.koog.agents.core.feature.tracing.Tracing",
)

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return AIAgent<String, String>(promptExecutor = executor) {
        installTracingWithFilter(llmTraceSink)
        installExtraFeatures()
    }
}

private fun GraphAIAgent.FeatureContext.installTracingWithFilter(
    llmTraceSink: MutableList<FeatureMessage>,
) {
    val tracingFeature = tracingClassNames
        .asSequence()
        .mapNotNull(::loadSingletonObject)
        .firstOrNull()
        ?: return

    val installSucceeded = runCatching {
        installFeature(tracingFeature) { config ->
            attachTraceFilter(config, llmTraceSink)
        }
    }.getOrDefault(false)

    if (!installSucceeded) {
        runCatching { installFeature(tracingFeature, null) }
    }
}

private fun GraphAIAgent.FeatureContext.installFeature(
    feature: Any,
    configBlock: ((Any?) -> Unit)?,
): Boolean {
    val installMethods = javaClass.methods.filter { method ->
        method.name == "install" && method.parameterCount in 1..2
    }

    for (method in installMethods) {
        val parameters = method.parameterTypes
        if (!parameters.first().isInstance(feature)) {
            continue
        }

        val invoked = runCatching {
            when {
                method.parameterCount == 1 -> {
                    method.invoke(this, feature)
                    true
                }
                configBlock != null && Function1::class.java.isAssignableFrom(parameters[1]) -> {
                    method.invoke(this, feature, { config: Any? -> configBlock(config) })
                    true
                }
                else -> false
            }
        }.getOrDefault(false)

        if (invoked) {
            return true
        }
    }

    return false
}

private fun attachTraceFilter(
    config: Any?,
    llmTraceSink: MutableList<FeatureMessage>,
) {
    if (config == null) {
        return
    }

    val sinkConsumer: (Any?) -> Unit = { message ->
        val featureMessage = message as? FeatureMessage
        if (featureMessage != null && featureMessage.isTrackedLlmEvent()) {
            llmTraceSink.add(featureMessage)
        }
    }

    setViaSetterNames(
        target = config,
        value = sinkConsumer,
        names = listOf("setSink", "setMessageSink", "setTraceSink", "setCollector", "setConsumer"),
    )
    setViaSetterNames(
        target = config,
        value = { message: Any? -> message is FeatureMessage && message.isTrackedLlmEvent() },
        names = listOf("setFilter", "setMessageFilter", "setTraceFilter", "setPredicate"),
    )
    callHandlerNames(
        target = config,
        value = sinkConsumer,
        names = listOf("onMessage", "messageSink", "sink", "collector", "consumer", "addListener"),
    )
}

private fun FeatureMessage.isTrackedLlmEvent(): Boolean {
    val name = javaClass.simpleName.lowercase()
    val mentionsLlm = "llm" in name || "prompt" in name
    val isStart = "start" in name || "starting" in name
    val isComplete = "complete" in name || "completed" in name || "completion" in name
    return mentionsLlm && (isStart || isComplete)
}

private fun setViaSetterNames(
    target: Any,
    value: Any,
    names: List<String>,
) {
    for (name in names) {
        target.javaClass.methods
            .firstOrNull { method ->
                method.name == name &&
                    method.parameterCount == 1 &&
                    isAssignable(method.parameterTypes[0], value)
            }
            ?.let { method ->
                runCatching { method.invoke(target, value) }
                return
            }
    }
}

private fun callHandlerNames(
    target: Any,
    value: Any,
    names: List<String>,
) {
    for (name in names) {
        target.javaClass.methods
            .firstOrNull { method ->
                method.name == name &&
                    method.parameterCount == 1 &&
                    isAssignable(method.parameterTypes[0], value)
            }
            ?.let { method ->
                runCatching { method.invoke(target, value) }
                return
            }
    }
}

private fun isAssignable(parameterType: Class<*>, value: Any): Boolean {
    return parameterType.isInstance(value) ||
        parameterType == Function1::class.java && value is Function1<*, *>
}

private fun loadSingletonObject(className: String): Any? {
    val clazz = runCatching { Class.forName(className) }.getOrNull() ?: return null
    return runCatching { clazz.getField("INSTANCE").get(null) }.getOrElse {
        runCatching { clazz.getDeclaredConstructor().newInstance() }.getOrNull()
    }
}
