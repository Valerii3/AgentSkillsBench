package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installFilteredTracing(llmTraceSink)
        installExtraFeatures()
    }

    val config = AIAgentConfig(
        prompt = prompt("task13-tracing-filter") {
            system("Respond to the user's input.")
        },
        model = mockk<LLModel>(relaxed = true),
        maxAgentIterations = 1,
    )

    return constructGraphAgent(executor, config, featureInstaller)
}

private fun constructGraphAgent(
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val graphAgentClass = GraphAIAgent::class.java
    val candidates = buildList {
        addAll(graphAgentClass.constructors)
        addAll(
            graphAgentClass.methods.filter {
                Modifier.isStatic(it.modifiers) && (
                    graphAgentClass.isAssignableFrom(it.returnType) ||
                        AIAgent::class.java.isAssignableFrom(it.returnType)
                )
            },
        )
    }

    for (candidate in candidates) {
        val args = when (candidate) {
            is Constructor<*> -> buildArguments(candidate.parameterTypes, executor, config, featureInstaller)
            is Method -> buildArguments(candidate.parameterTypes, executor, config, featureInstaller)
            else -> null
        } ?: continue

        try {
            val instance = when (candidate) {
                is Constructor<*> -> candidate.newInstance(*args)
                is Method -> candidate.invoke(null, *args)
                else -> null
            }
            @Suppress("UNCHECKED_CAST")
            return instance as AIAgent<String, String>
        } catch (_: Throwable) {
            // Try the next candidate.
        }
    }

    error("Unable to construct GraphAIAgent from the available runtime API")
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: AIAgentConfig,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val result = arrayOfNulls<Any?>(parameterTypes.size)
    var usedExecutor = false
    var usedConfig = false
    var usedInstaller = false

    for ((index, parameterType) in parameterTypes.withIndex()) {
        when {
            parameterType.isAssignableFrom(executor::class.java) -> {
                result[index] = executor
                usedExecutor = true
            }

            parameterType.isAssignableFrom(config::class.java) || parameterType.name.contains("AIAgentConfig") -> {
                result[index] = config
                usedConfig = true
            }

            isFunctionParameter(parameterType) -> {
                result[index] = featureInstaller
                usedInstaller = true
            }

            parameterType.name.contains("PromptExecutor") -> {
                result[index] = executor
                usedExecutor = true
            }

            parameterType.name.contains("GraphAIAgent") && parameterType.name.contains("FeatureContext") -> {
                result[index] = featureInstaller
                usedInstaller = true
            }

            else -> return null
        }
    }

    return if (usedExecutor || usedConfig || usedInstaller) result else null
}

private fun isFunctionParameter(parameterType: Class<*>): Boolean {
    return parameterType.name.contains("Function")
        || parameterType.name.contains("kotlin.jvm.functions")
        || parameterType.name.contains("Function1")
        || parameterType.name.contains("Function2")
}

private fun GraphAIAgent.FeatureContext.installFilteredTracing(llmTraceSink: MutableList<FeatureMessage>) {
    val filteredSink = FilteredTraceSink(llmTraceSink)
    val contextClass = this::class.java

    val methodCandidates = contextClass.methods
        .asSequence()
        .filter { method ->
            val name = method.name.lowercase()
            name.contains("trac") || name.contains("install") || name.contains("feature") || name.contains("trace")
        }
        .sortedBy { it.parameterCount }
        .toList()

    for (method in methodCandidates) {
        val args = buildTracingInvocationArgs(method.parameterTypes, filteredSink)
        if (args != null) {
            try {
                method.invoke(this, *args)
                return
            } catch (_: Throwable) {
                // Try the next candidate.
            }
        }
    }

    // Fallback: if the API exposes a tracing-like mutable property, wire it by name.
    configureTracingTarget(this, filteredSink)
}

private fun buildTracingInvocationArgs(
    parameterTypes: Array<Class<*>>,
    filteredSink: FilteredTraceSink,
): Array<Any?>? {
    if (parameterTypes.isEmpty()) return null

    val tracingFeature = locateTracingFeatureInstance()
    val configLambda: (Any?) -> Unit = { target ->
        if (target != null) {
            configureTracingTarget(target, filteredSink)
        }
    }

    val result = arrayOfNulls<Any?>(parameterTypes.size)
    var matched = false

    for ((index, parameterType) in parameterTypes.withIndex()) {
        when {
            tracingFeature != null && parameterType.isAssignableFrom(tracingFeature.javaClass) -> {
                result[index] = tracingFeature
                matched = true
            }

            isFunctionParameter(parameterType) -> {
                result[index] = configLambda
                matched = true
            }

            MutableCollection::class.java.isAssignableFrom(parameterType)
                || MutableList::class.java.isAssignableFrom(parameterType)
                || Collection::class.java.isAssignableFrom(parameterType)
                || parameterType.name.contains("Sink", ignoreCase = true)
                || parameterType.name.contains("Collector", ignoreCase = true) -> {
                result[index] = filteredSink
                matched = true
            }

            else -> return null
        }
    }

    return if (matched) result else null
}

private fun configureTracingTarget(target: Any, filteredSink: FilteredTraceSink) {
    val targetClass = target::class.java

    // Prefer callbacks and setters that can receive a handler.
    for (method in targetClass.methods) {
        val name = method.name.lowercase()
        if (!name.contains("sink") && !name.contains("trace") && !name.contains("message") && !name.contains("collector")) {
            continue
        }

        val args = when (method.parameterTypes.size) {
            1 -> arrayOf(argumentForTraceMethod(method.parameterTypes[0], filteredSink))
            else -> null
        }

        if (args == null) continue
        if (args.any { it == null && method.parameterTypes.isNotEmpty() }) continue
        try {
            method.invoke(target, *args)
            return
        } catch (_: Throwable) {
            // Keep searching.
        }
    }

    for (field in targetClass.declaredFields + targetClass.fields) {
        val name = field.name.lowercase()
        if (!name.contains("sink") && !name.contains("trace") && !name.contains("message") && !name.contains("collector")) {
            continue
        }
        if (setTraceField(field, target, filteredSink)) {
            return
        }
    }
}

private fun argumentForTraceMethod(parameterType: Class<*>, filteredSink: FilteredTraceSink): Any? {
    return when {
        MutableCollection::class.java.isAssignableFrom(parameterType)
            || MutableList::class.java.isAssignableFrom(parameterType)
            || Collection::class.java.isAssignableFrom(parameterType)
            || parameterType.name.contains("Sink", ignoreCase = true)
            || parameterType.name.contains("Collector", ignoreCase = true) -> filteredSink

        isFunctionParameter(parameterType)
            || parameterType.name.contains("Consumer", ignoreCase = true)
            || parameterType.name.contains("Handler", ignoreCase = true)
            || parameterType.name.contains("Callback", ignoreCase = true) -> {
            val handler: (Any?) -> Unit = { event ->
                if (event is FeatureMessage && isLlmTraceMessage(event)) {
                    filteredSink.add(event)
                }
            }
            handler
        }

        else -> null
    }
}

private fun setTraceField(field: Field, target: Any, filteredSink: FilteredTraceSink): Boolean {
    return try {
        field.isAccessible = true
        when {
            MutableCollection::class.java.isAssignableFrom(field.type)
                || MutableList::class.java.isAssignableFrom(field.type)
                || Collection::class.java.isAssignableFrom(field.type)
                || field.type.name.contains("Sink", ignoreCase = true)
                || field.type.name.contains("Collector", ignoreCase = true) -> {
                field.set(target, filteredSink)
                true
            }

            isFunctionParameter(field.type)
                || field.type.name.contains("Consumer", ignoreCase = true)
                || field.type.name.contains("Handler", ignoreCase = true)
                || field.type.name.contains("Callback", ignoreCase = true) -> {
                val handler: (Any?) -> Unit = { event ->
                    if (event is FeatureMessage && isLlmTraceMessage(event)) {
                        filteredSink.add(event)
                    }
                }
                field.set(target, handler)
                true
            }

            else -> false
        }
    } catch (_: Throwable) {
        false
    }
}

private fun locateTracingFeatureInstance(): Any? {
    val candidates = listOf(
        "ai.koog.agents.features.tracing.feature.Tracing",
        "ai.koog.agents.features.tracing.Tracing",
    )

    for (className in candidates) {
        val klass = runCatching { Class.forName(className) }.getOrNull() ?: continue
        val objectInstance = runCatching { klass.getField("INSTANCE").get(null) }.getOrNull()
        if (objectInstance != null) return objectInstance
        val enumConstant = klass.enumConstants?.firstOrNull()
        if (enumConstant != null) return enumConstant
        val ctor = runCatching { klass.getDeclaredConstructor() }.getOrNull()
        if (ctor != null) {
            return runCatching {
                ctor.isAccessible = true
                ctor.newInstance()
            }.getOrNull()
        }
    }

    return null
}

private fun isLlmTraceMessage(message: FeatureMessage): Boolean {
    val name = message::class.java.simpleName.lowercase()
    val text = message.toString().lowercase()
    return isLlmLifecycleName(name) || isLlmLifecycleName(text)
}

private fun isLlmLifecycleName(value: String): Boolean {
    val hasLlm = value.contains("llm")
    val isStart = value.contains("start") || value.contains("begin")
    val isComplete = value.contains("complete") || value.contains("finish") || value.contains("end")
    return hasLlm && (isStart || isComplete)
}

private class FilteredTraceSink(
    private val delegate: MutableList<FeatureMessage>,
) : MutableList<FeatureMessage> by delegate {
    override fun add(element: FeatureMessage): Boolean {
        return if (isLlmTraceMessage(element)) delegate.add(element) else false
    }

    override fun add(index: Int, element: FeatureMessage) {
        if (isLlmTraceMessage(element)) delegate.add(index, element)
    }

    override fun addAll(elements: Collection<FeatureMessage>): Boolean {
        var changed = false
        for (element in elements) {
            changed = add(element) || changed
        }
        return changed
    }

    override fun addAll(index: Int, elements: Collection<FeatureMessage>): Boolean {
        var offset = index
        var changed = false
        for (element in elements) {
            if (isLlmTraceMessage(element)) {
                delegate.add(offset, element)
                offset += 1
                changed = true
            }
        }
        return changed
    }

    override fun set(index: Int, element: FeatureMessage): FeatureMessage {
        return if (isLlmTraceMessage(element)) {
            delegate.set(index, element)
        } else {
            delegate[index]
        }
    }
}
