package koogbench.task13

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.feature.message.FeatureMessage
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Executable
import java.util.function.Consumer
import java.util.function.Predicate

fun buildAgent(
    executor: PromptExecutor,
    llmTraceSink: MutableList<FeatureMessage>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: (Any?) -> Unit = featureInstaller@{ context ->
        if (context == null) return@featureInstaller

        if (context is GraphAIAgent.FeatureContext) {
            with(context) {
                installExtraFeatures()
            }
        }

        installFilteredTracing(context, llmTraceSink)
    }

    val agent = createGraphAgentReflectively(executor, featureInstaller)
    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createGraphAgentReflectively(
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): Any {
    val candidateClassNames = listOf(
        "ai.koog.agents.core.agent.GraphAIAgent",
        "ai.koog.agents.core.agent.GraphAIAgentKt",
        "ai.koog.agents.core.agent.AIAgentKt",
    )

    for (className in candidateClassNames) {
        val klass = runCatching { Class.forName(className) }.getOrNull() ?: continue

        tryConstruct(klass.constructors.asList(), null, executor, featureInstaller)?.let { return it }
        tryConstruct(klass.declaredConstructors.asList(), null, executor, featureInstaller)?.let { return it }

        val companion = runCatching { klass.getField("Companion").get(null) }.getOrNull()
        if (companion != null) {
            tryConstruct(companion.javaClass.methods.asList(), companion, executor, featureInstaller)?.let { return it }
            tryConstruct(companion.javaClass.declaredMethods.asList(), companion, executor, featureInstaller)?.let { return it }
        }

        tryConstruct(klass.methods.asList(), null, executor, featureInstaller)?.let { return it }
        tryConstruct(klass.declaredMethods.asList(), null, executor, featureInstaller)?.let { return it }
    }

    error("Unable to construct Koog GraphAIAgent reflectively")
}

private fun tryConstruct(
    executables: List<Executable>,
    target: Any?,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): Any? {
    val candidates = executables
        .filter { isUsableCandidate(it) && looksLikeFactory(it) }
        .sortedWith(
            compareByDescending<Executable> { hasFeatureLambdaParameter(it) }
                .thenByDescending { it.parameterCount }
        )

    for (executable in candidates) {
        val args = buildArguments(executable.parameterTypes, executor, featureInstaller) ?: continue
        val result = runCatching {
            when (executable) {
                is java.lang.reflect.Constructor<*> -> executable.newInstance(*args)
                is java.lang.reflect.Method -> executable.invoke(target, *args)
                else -> null
            }
        }.getOrNull()

        if (result != null) {
            return result
        }
    }
    return null
}

private fun hasFeatureLambdaParameter(executable: Executable): Boolean {
    return executable.parameterTypes.any { parameterType ->
        isFunctionType(parameterType) || parameterType.name.contains("Consumer", ignoreCase = true)
    }
}

private fun isUsableCandidate(executable: Executable): Boolean {
    if (executable.parameterTypes.any { it.name == "kotlin.jvm.internal.DefaultConstructorMarker" }) {
        return false
    }
    return executable.parameterCount in 1..5
}

private fun looksLikeFactory(executable: Executable): Boolean {
    val name = when (executable) {
        is java.lang.reflect.Constructor<*> -> executable.declaringClass.simpleName
        is java.lang.reflect.Method -> executable.name
        else -> ""
    }.lowercase()

    return name.contains("agent") ||
        name.contains("build") ||
        name.contains("create") ||
        name.contains("invoke") ||
        name.contains("of") ||
        name.contains("from")
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: (Any?) -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var usedExecutor = false

    for ((index, parameterType) in parameterTypes.withIndex()) {
        val arg = when {
            parameterType.isInstance(executor) || parameterType.isAssignableFrom(executor.javaClass) -> {
                usedExecutor = true
                executor
            }

            isFunctionType(parameterType) -> featureInstaller
            parameterType.name.contains("Consumer", ignoreCase = true) -> Consumer<Any?> { featureInstaller(it) }
            parameterType == String::class.java -> "koogbench-task13"
            parameterType == java.lang.Boolean.TYPE || parameterType == java.lang.Boolean::class.java -> false
            parameterType == java.lang.Integer.TYPE || parameterType == java.lang.Integer::class.java -> 0
            parameterType == java.lang.Long.TYPE || parameterType == java.lang.Long::class.java -> 0L
            parameterType == java.lang.Double.TYPE || parameterType == java.lang.Double::class.java -> 0.0
            parameterType == java.lang.Float.TYPE || parameterType == java.lang.Float::class.java -> 0f
            !parameterType.isPrimitive -> null
            else -> return null
        }

        if (arg == null && parameterType.isPrimitive) {
            return null
        }

        args[index] = arg
    }

    return if (usedExecutor) args else null
}

private fun isFunctionType(parameterType: Class<*>): Boolean {
    if (parameterType.name.startsWith("kotlin.jvm.functions.Function")) {
        return true
    }
    if (parameterType.name == "kotlin.Function" || parameterType.name.startsWith("kotlin.Function")) {
        return true
    }
    return false
}

private fun installFilteredTracing(target: Any, llmTraceSink: MutableList<FeatureMessage>) {
    val visited = mutableSetOf<Int>()
    configureTracingTarget(target, llmTraceSink, visited, 0)
}

private fun configureTracingTarget(
    target: Any,
    llmTraceSink: MutableList<FeatureMessage>,
    visited: MutableSet<Int>,
    depth: Int,
) {
    if (depth > 4) return

    val identity = System.identityHashCode(target)
    if (!visited.add(identity)) return

    attemptTracingFeatureInstall(target, llmTraceSink, visited, depth)

    val klass = target.javaClass
    val tracingFunction: (Any?) -> Boolean = tracingFunction@{ receiver ->
        when (receiver) {
            null -> false
            is FeatureMessage -> {
                val match = isLlmTraceMessage(receiver)
                if (match) {
                    llmTraceSink.add(receiver)
                }
                match
            }
            else -> {
                configureTracingTarget(receiver, llmTraceSink, visited, depth + 1)
                false
            }
        }
    }
    val tracingConsumer: Consumer<Any?> = Consumer { receiver ->
        when (receiver) {
            null -> Unit
            is FeatureMessage -> {
                if (isLlmTraceMessage(receiver)) {
                    llmTraceSink.add(receiver)
                }
            }
            else -> configureTracingTarget(receiver, llmTraceSink, visited, depth + 1)
        }
    }

    for (method in klass.methods.asList() + klass.declaredMethods.asList()) {
        if (!method.name.contains("trace", ignoreCase = true) &&
            !method.name.contains("message", ignoreCase = true) &&
            !method.name.contains("handler", ignoreCase = true) &&
            !method.name.contains("listener", ignoreCase = true) &&
            !method.name.contains("sink", ignoreCase = true)
        ) {
            continue
        }

        method.isAccessible = true
        val args = buildTracingArguments(method.parameterTypes, llmTraceSink, tracingFunction, tracingConsumer)
        if (args != null) {
            runCatching { method.invoke(target, *args) }.getOrNull()
        }
    }

    for (method in klass.methods.asList() + klass.declaredMethods.asList()) {
        if (method.parameterCount != 0) continue
        if (!method.name.contains("trace", ignoreCase = true) &&
            !method.name.contains("tracing", ignoreCase = true)
        ) {
            continue
        }

        method.isAccessible = true
        val nested = runCatching { method.invoke(target) }.getOrNull() ?: continue
        configureTracingTarget(nested, llmTraceSink, visited, depth + 1)
    }
}

private fun attemptTracingFeatureInstall(
    target: Any,
    llmTraceSink: MutableList<FeatureMessage>,
    visited: MutableSet<Int>,
    depth: Int,
) {
    val tracingFeature = loadTracingSingleton() ?: return
    val klass = target.javaClass
    val tracingClass = tracingFeature.javaClass
    val tracingFunction: (Any?) -> Boolean = tracingFunction@{ receiver ->
        when (receiver) {
            null -> false
            is FeatureMessage -> {
                val match = isLlmTraceMessage(receiver)
                if (match) {
                    llmTraceSink.add(receiver)
                }
                match
            }
            else -> {
                configureTracingTarget(receiver, llmTraceSink, visited, depth + 1)
                false
            }
        }
    }
    val tracingConsumer: Consumer<Any?> = Consumer { receiver ->
        when (receiver) {
            null -> Unit
            is FeatureMessage -> {
                if (isLlmTraceMessage(receiver)) {
                    llmTraceSink.add(receiver)
                }
            }
            else -> configureTracingTarget(receiver, llmTraceSink, visited, depth + 1)
        }
    }

    for (method in klass.methods.asList() + klass.declaredMethods.asList()) {
        if (!method.name.contains("trace", ignoreCase = true) &&
            !method.name.contains("feature", ignoreCase = true) &&
            !method.name.contains("install", ignoreCase = true) &&
            !method.name.contains("use", ignoreCase = true)
        ) {
            continue
        }

        if (method.parameterCount == 0) continue

        val parameterTypes = method.parameterTypes
        val args = arrayOfNulls<Any?>(parameterTypes.size)
        var matched = false

        for ((index, parameterType) in parameterTypes.withIndex()) {
            val arg = when {
                parameterType.isAssignableFrom(tracingClass) -> {
                    matched = true
                    tracingFeature
                }
                isFunctionType(parameterType) -> {
                    matched = true
                    tracingFunction
                }
                parameterType.name.contains("Predicate", ignoreCase = true) -> {
                    matched = true
                    Predicate<Any?> { tracingFunction(it) }
                }
                parameterType.name.contains("Consumer", ignoreCase = true) -> {
                    matched = true
                    tracingConsumer
                }
                MutableList::class.java.isAssignableFrom(parameterType) || List::class.java.isAssignableFrom(parameterType) -> {
                    matched = true
                    llmTraceSink
                }
                else -> null
            }

            if (arg == null && parameterType.isPrimitive) {
                matched = false
                break
            }
            args[index] = arg
        }

        if (!matched) continue

        method.isAccessible = true
        runCatching { method.invoke(target, *args) }.getOrNull()
    }
}

private fun loadTracingSingleton(): Any? {
    val tracingClass = runCatching { Class.forName("ai.koog.agents.core.feature.tracing.Tracing") }.getOrNull()
        ?: return null

    runCatching {
        val field = tracingClass.getField("INSTANCE")
        field.get(null)
    }.getOrNull()?.let { return it }

    return runCatching { tracingClass.getDeclaredConstructor().newInstance() }.getOrNull()
}

private fun buildTracingArguments(
    parameterTypes: Array<Class<*>>,
    llmTraceSink: MutableList<FeatureMessage>,
    tracingFunction: (Any?) -> Boolean,
    tracingConsumer: Consumer<Any?>,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)

    for ((index, parameterType) in parameterTypes.withIndex()) {
        val arg = when {
            MutableList::class.java.isAssignableFrom(parameterType) || List::class.java.isAssignableFrom(parameterType) -> llmTraceSink
            isFunctionType(parameterType) -> tracingFunction
            parameterType.name.contains("Predicate", ignoreCase = true) -> Predicate<Any?> { tracingFunction(it) }
            parameterType.name.contains("Consumer", ignoreCase = true) -> tracingConsumer
            !parameterType.isPrimitive -> null
            else -> return null
        }

        if (arg == null && parameterType.isPrimitive) {
            return null
        }

        args[index] = arg
    }

    return args
}

private fun isLlmTraceMessage(message: Any?): Boolean {
    val text = message?.javaClass?.simpleName.orEmpty().lowercase()
    if (text.isEmpty()) return false

    val hasLlm = text.contains("llm")
    val hasStart = text.contains("start") || text.contains("begin")
    val hasComplete = text.contains("complete") || text.contains("finish") || text.contains("end")

    return hasLlm && (hasStart || hasComplete)
}
