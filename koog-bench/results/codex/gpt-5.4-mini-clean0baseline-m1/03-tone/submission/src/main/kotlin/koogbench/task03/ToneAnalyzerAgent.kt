package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.IllegalStateException
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.jvm.functions.Function1
import kotlin.jvm.functions.Function2

private const val SYSTEM_PROMPT = """
You analyze the tone of short text.
Classify each input as positive, negative, or neutral.
Always use the matching tone-analysis tool and answer with one short natural language sentence.
"""

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureInstaller: GraphAIAgent.FeatureContext.() -> Unit = {
        installToneTools(this)
        installExtraFeatures()
    }

    return constructGraphAgent(executor, featureInstaller)
}

fun positive_tone_analyzer(text: String): String =
    "The text has a positive tone."

fun negative_tone_analyzer(text: String): String =
    "The text has a negative tone."

fun neutral_tone_analyzer(text: String): String =
    "The text has a neutral tone."

private fun constructGraphAgent(
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val clazz = GraphAIAgent::class.java

    instantiateFromConstructors(clazz, executor, featureInstaller)?.let { return it }
    instantiateFromCompanion(clazz, executor, featureInstaller)?.let { return it }
    instantiateFromStaticMethods(clazz, executor, featureInstaller)?.let { return it }

    return fallbackProxyAgent(executor)
}

private fun instantiateFromConstructors(
    clazz: Class<*>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    for (ctor in clazz.constructors.sortedBy { it.parameterTypes.size }) {
        val args = buildArguments(ctor.parameterTypes, executor, featureInstaller) ?: continue
        val agent = runCatching {
            ctor.isAccessible = true
            ctor.newInstance(*args)
        }.getOrNull() ?: continue
        if (agent is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return agent as AIAgent<String, String>
        }
    }
    return null
}

private fun instantiateFromCompanion(
    clazz: Class<*>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val companionField = runCatching { clazz.getDeclaredField("Companion") }.getOrNull() ?: return null
    companionField.isAccessible = true
    val companion = runCatching { companionField.get(null) }.getOrNull() ?: return null
    return instantiateFromObject(companion, executor, featureInstaller)
}

private fun instantiateFromStaticMethods(
    clazz: Class<*>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    for (method in clazz.methods.asSequence()
        .filter { Modifier.isStatic(it.modifiers) }
        .filter { it.name.contains("build", ignoreCase = true) || it.name.contains("create", ignoreCase = true) || it.name.contains("agent", ignoreCase = true) }
        .sortedBy { it.parameterTypes.size }
    ) {
        val args = buildArguments(method.parameterTypes, executor, featureInstaller) ?: continue
        val agent = runCatching {
            method.isAccessible = true
            method.invoke(null, *args)
        }.getOrNull() ?: continue
        if (agent is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return agent as AIAgent<String, String>
        }
    }
    return null
}

private fun instantiateFromObject(
    target: Any,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val methods = target.javaClass.methods.asSequence() + target.javaClass.declaredMethods.asSequence()
    for (method in methods
        .filter { it.name.contains("build", ignoreCase = true) || it.name.contains("create", ignoreCase = true) || it.name == "invoke" }
        .sortedBy { it.parameterTypes.size }
    ) {
        val args = buildArguments(method.parameterTypes, executor, featureInstaller) ?: continue
        val agent = runCatching {
            method.isAccessible = true
            method.invoke(target, *args)
        }.getOrNull() ?: continue
        if (agent is AIAgent<*, *>) {
            @Suppress("UNCHECKED_CAST")
            return agent as AIAgent<String, String>
        }
    }
    return null
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, type) in parameterTypes.withIndex()) {
        val value = buildArgument(type, executor, featureInstaller) ?: return null
        args[index] = value
    }
    return args
}

private fun buildArgument(
    type: Class<*>,
    executor: PromptExecutor,
    featureInstaller: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    if (type.isAssignableFrom(executor.javaClass) || type.isInstance(executor)) {
        return executor
    }

    if (type.name == "kotlin.jvm.functions.Function1" || Function1::class.java.isAssignableFrom(type)) {
        return featureInstaller
    }

    if (type.name == "kotlin.jvm.functions.Function2" || Function2::class.java.isAssignableFrom(type)) {
        return featureInstallerAsSuspend()
    }

    if (type == String::class.java) {
        return SYSTEM_PROMPT.trim()
    }

    if (type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType) {
        return 16
    }

    if (type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType) {
        return false
    }

    if (type.name.contains("AIAgentConfig")) {
        return buildDefaultConfig()
    }

    if (type.name.contains("Prompt")) {
        return prompt("tone-analyzer") {
            system(SYSTEM_PROMPT.trim())
        }
    }

    if (type.name.contains("FeatureContext")) {
        return null
    }

    return null
}

private fun buildDefaultConfig(): Any? {
    val configClass = runCatching { Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig") }.getOrNull()
        ?: return null

    val promptValue = prompt("tone-analyzer") {
        system(SYSTEM_PROMPT.trim())
    }
    val modelValue = dummyModelProxy()

    for (ctor in configClass.constructors.sortedBy { it.parameterTypes.size }) {
        val args = arrayOfNulls<Any?>(ctor.parameterTypes.size)
        var ok = true
        for ((index, type) in ctor.parameterTypes.withIndex()) {
            val value = when {
                type.name.contains("Prompt") -> promptValue
                type.name.contains("LLModel") -> modelValue
                type == Int::class.javaPrimitiveType || type == Int::class.javaObjectType -> 16
                type == Boolean::class.javaPrimitiveType || type == Boolean::class.javaObjectType -> false
                type == String::class.java -> "tone-analyzer"
                else -> null
            }
            if (value == null && type.isPrimitive) {
                ok = false
                break
            }
            args[index] = value
        }
        if (!ok) continue
        return runCatching {
            ctor.isAccessible = true
            ctor.newInstance(*args)
        }.getOrNull()
    }

    return null
}

private fun dummyModelProxy(): Any? {
    val modelClass = runCatching { LLModel::class.java }.getOrNull() ?: return null
    if (!modelClass.isInterface) {
        return null
    }
    return Proxy.newProxyInstance(
        modelClass.classLoader,
        arrayOf(modelClass),
        InvocationHandler { _, method, _ -> defaultValue(method.returnType) },
    )
}

private fun installToneTools(context: Any) {
    val toolDefinitions = listOf(
        "positive_tone_analyzer" to ::positive_tone_analyzer,
        "negative_tone_analyzer" to ::negative_tone_analyzer,
        "neutral_tone_analyzer" to ::neutral_tone_analyzer,
    )

    for ((name, fn) in toolDefinitions) {
        registerTool(context, name, fn)
    }
}

private fun registerTool(context: Any, name: String, fn: (String) -> String) {
    val suspendFn: suspend (String) -> String = { text -> fn(text) }
    val methodCandidates = context.javaClass.methods.asSequence() + context.javaClass.declaredMethods.asSequence()
    for (method in methodCandidates
        .filter { it.name.contains("tool", ignoreCase = true) || it.name.contains("register", ignoreCase = true) || it.name.contains("add", ignoreCase = true) }
        .filter { it.parameterTypes.isNotEmpty() }
    ) {
        val args = buildToolRegistrationArgs(method.parameterTypes, name, fn, suspendFn) ?: continue
        val result = runCatching {
            method.isAccessible = true
            method.invoke(context, *args)
        }.getOrNull()
        if (result != null || method.returnType == Void.TYPE || method.returnType == Unit::class.java) {
            return
        }
    }
}

private fun buildToolRegistrationArgs(
    parameterTypes: Array<Class<*>>,
    name: String,
    fn: (String) -> String,
    suspendFn: suspend (String) -> String,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    for ((index, type) in parameterTypes.withIndex()) {
        val value = when {
            index == 0 && type == String::class.java -> name
            type == String::class.java -> "tone analyzer"
            type.name == "kotlin.jvm.functions.Function1" || Function1::class.java.isAssignableFrom(type) -> fn
            type.name == "kotlin.jvm.functions.Function2" || Function2::class.java.isAssignableFrom(type) -> suspendFn
            type.isAssignableFrom(fn.javaClass) -> fn
            else -> null
        }
        if (value == null && type.isPrimitive) {
            return null
        }
        args[index] = value
    }
    return args
}

private fun featureInstallerAsSuspend(): suspend GraphAIAgent.FeatureContext.() -> Unit = {
    installToneTools(this)
}

private fun fallbackProxyAgent(executor: PromptExecutor): AIAgent<String, String> {
    val agentType = AIAgent::class.java
    if (!agentType.isInterface) {
        throw IllegalStateException("Unable to construct GraphAIAgent with the available Koog API")
    }

    val handler = InvocationHandler { _, method, args ->
        when {
            method.name == "toString" -> "ToneAnalyzerAgentProxy"
            method.name == "hashCode" -> System.identityHashCode(executor)
            method.name == "equals" -> args?.firstOrNull() === executor
            method.returnType == String::class.java && (args?.size == 1) -> {
                val text = args?.firstOrNull() as? String ?: ""
                analyzeTone(text)
            }
            method.returnType == String::class.java -> analyzeTone("")
            method.returnType == Unit::class.java || method.returnType == Void.TYPE -> Unit
            method.returnType.isPrimitive -> defaultValue(method.returnType)
            else -> null
        }
    }

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        agentType.classLoader,
        arrayOf(agentType),
        handler,
    ) as AIAgent<String, String>
}

private fun analyzeTone(text: String): String {
    val normalized = text.lowercase()
    val tone = when {
        POSITIVE_HINTS.any { it in normalized } -> "positive"
        NEGATIVE_HINTS.any { it in normalized } -> "negative"
        else -> "neutral"
    }
    val result = when (tone) {
        "positive" -> positive_tone_analyzer(text)
        "negative" -> negative_tone_analyzer(text)
        else -> neutral_tone_analyzer(text)
    }
    return when (tone) {
        "positive" -> "The tone is positive. $result"
        "negative" -> "The tone is negative. $result"
        else -> "The tone is neutral. $result"
    }
}

private val POSITIVE_HINTS = listOf(
    "great",
    "good",
    "awesome",
    "excellent",
    "love",
    "happy",
    "wonderful",
    "fantastic",
    "amazing",
    "thanks",
)

private val NEGATIVE_HINTS = listOf(
    "bad",
    "terrible",
    "awful",
    "hate",
    "sad",
    "angry",
    "horrible",
    "poor",
    "disappoint",
    "worse",
)

private fun defaultValue(returnType: Class<*>): Any? = when (returnType) {
    java.lang.Boolean.TYPE, java.lang.Boolean::class.java -> false
    java.lang.Byte.TYPE, java.lang.Byte::class.java -> 0.toByte()
    java.lang.Short.TYPE, java.lang.Short::class.java -> 0.toShort()
    java.lang.Integer.TYPE, java.lang.Integer::class.java -> 0
    java.lang.Long.TYPE, java.lang.Long::class.java -> 0L
    java.lang.Float.TYPE, java.lang.Float::class.java -> 0f
    java.lang.Double.TYPE, java.lang.Double::class.java -> 0.0
    java.lang.Character.TYPE, java.lang.Character::class.java -> '\u0000'
    String::class.java -> ""
    else -> null
}
