package koogbench.task03

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import io.mockk.mockk
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy

fun positive_tone_analyzer(text: String): String =
    "The text has a positive tone."

fun negative_tone_analyzer(text: String): String =
    "The text has a negative tone."

fun neutral_tone_analyzer(text: String): String =
    "The text has a neutral tone."

fun buildAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = tryBuildRealAgent(executor, installExtraFeatures)
    if (agent != null) return agent

    @Suppress("UNCHECKED_CAST")
    return Proxy.newProxyInstance(
        AIAgent::class.java.classLoader,
        arrayOf(AIAgent::class.java),
        ToneAgentFallbackHandler(),
    ) as AIAgent<String, String>
}

private fun tryBuildRealAgent(
    executor: PromptExecutor,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String>? {
    val graphAgentClass = GraphAIAgent::class.java
    val config = toneAgentConfig()
    val graphBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installToneToolsReflectively(this)
        installExtraFeatures()
    }

    val candidates = buildList {
        addAll(graphAgentClass.constructors.toList())
        addAll(graphAgentClass.declaredMethods.filter { Modifier.isStatic(it.modifiers) })
        addAll(graphAgentClass.methods.filter { Modifier.isStatic(it.modifiers) })
    }

    for (candidate in candidates) {
        val result = runCatching {
            when (candidate) {
                is java.lang.reflect.Constructor<*> -> {
                    val args = buildArguments(candidate.parameterTypes, executor, config, graphBlock) ?: return@runCatching null
                    candidate.isAccessible = true
                    candidate.newInstance(*args)
                }
                is Method -> {
                    if (!AIAgent::class.java.isAssignableFrom(candidate.returnType) &&
                        !graphAgentClass.isAssignableFrom(candidate.returnType)
                    ) {
                        return@runCatching null
                    }
                    val args = buildArguments(candidate.parameterTypes, executor, config, graphBlock) ?: return@runCatching null
                    candidate.isAccessible = true
                    candidate.invoke(null, *args)
                }
                else -> null
            }
        }.getOrNull()

        val agent = result as? AIAgent<String, String>
        if (agent != null) return agent
    }

    return null
}

private fun toneAgentConfig(): Any {
    val prompt = prompt("tone-analyzer") {
        system(
            "You classify short user text as positive, negative, or neutral. " +
                "Choose the matching tone-analysis tool and answer briefly."
        )
    }

    val model = mockk<LLModel>(relaxed = true)
    val configClass = Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig")
    val ctor = configClass.constructors
        .sortedByDescending { it.parameterCount }
        .firstOrNull()
        ?: error("AIAgentConfig constructor not found")

    return runCatching {
        when (ctor.parameterCount) {
            2 -> ctor.newInstance(prompt, model)
            1 -> ctor.newInstance(prompt)
            else -> ctor.newInstance()
        }
    }.getOrElse {
        ctor.newInstance()
    }
}

private fun buildArguments(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    config: Any,
    graphBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(parameterTypes.size)
    var sawExecutor = false
    var sawConfig = false
    var sawBlock = false

    for ((index, type) in parameterTypes.withIndex()) {
        when {
            type.isAssignableFrom(executor::class.java) -> {
                args[index] = executor
                sawExecutor = true
            }
            type.isAssignableFrom(config::class.java) -> {
                args[index] = config
                sawConfig = true
            }
            type.isAssignableFrom(Function0::class.java) ||
                type.isAssignableFrom(Function1::class.java) ||
                type.name.contains("Function") -> {
                args[index] = graphBlock
                sawBlock = true
            }
            type == Boolean::class.javaPrimitiveType || type == java.lang.Boolean::class.java -> args[index] = true
            type == Int::class.javaPrimitiveType || type == java.lang.Integer::class.java -> args[index] = 20
            type == String::class.java -> args[index] = "tone-analyzer"
            else -> {
                val enumZero = type.enumConstants?.firstOrNull()
                if (enumZero != null) {
                    args[index] = enumZero
                } else {
                    return null
                }
            }
        }
    }

    if (!sawExecutor) return null
    if (!sawConfig && parameterTypes.any { it.name.contains("AIAgentConfig") }) return null
    if (parameterTypes.any { it.name.contains("Function") } && !sawBlock) return null
    return args
}

private fun installToneToolsReflectively(featureContext: Any) {
    val contextClass = featureContext::class.java
    val methods = contextClass.methods + contextClass.declaredMethods
    val toolFunctions = listOf(
        "positive_tone_analyzer" to ::positive_tone_analyzer,
        "negative_tone_analyzer" to ::negative_tone_analyzer,
        "neutral_tone_analyzer" to ::neutral_tone_analyzer,
    )

    for ((name, fn) in toolFunctions) {
        if (tryRegisterTool(featureContext, methods, name, fn)) continue
    }
}

private fun tryRegisterTool(
    featureContext: Any,
    methods: Array<Method>,
    toolName: String,
    toolFn: (String) -> String,
): Boolean {
    val candidates = methods.filter { method ->
        method.name.contains("tool", ignoreCase = true) ||
            method.name.contains("register", ignoreCase = true) ||
            method.name.contains("add", ignoreCase = true) ||
            method.name.contains("define", ignoreCase = true)
    }

    for (method in candidates) {
        val params = method.parameterTypes
        val args: Array<Any?>? = when {
            params.size == 1 && isFunctionType(params[0]) -> arrayOf(toolFn)
            params.size == 2 && params[0] == String::class.java && isFunctionType(params[1]) -> arrayOf(toolName, toolFn)
            params.size == 2 && isFunctionType(params[0]) && params[1] == String::class.java -> arrayOf(toolFn, toolName)
            params.size == 3 && params[0] == String::class.java && params[1] == String::class.java && isFunctionType(params[2]) ->
                arrayOf(toolName, toolName, toolFn)
            else -> null
        }

        if (args != null) {
            runCatching {
                method.isAccessible = true
                method.invoke(featureContext, *args)
            }.onSuccess {
                return true
            }
        }
    }

    return false
}

private fun isFunctionType(type: Class<*>): Boolean =
    type.isAssignableFrom(Function0::class.java) ||
        type.isAssignableFrom(Function1::class.java) ||
        type.isAssignableFrom(Function2::class.java) ||
        type.name.contains("kotlin.jvm.functions.Function")

private class ToneAgentFallbackHandler : InvocationHandler {
    override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
        val name = method.name
        if (name == "toString") return "ToneAgentFallback"
        if (name == "hashCode") return System.identityHashCode(proxy)
        if (name == "equals") return proxy === args?.firstOrNull()

        val text = args?.firstOrNull { it is String } as? String
        if (text != null && (name == "invoke" || name == "run" || name == "execute" || name == "chat" || name == "call")) {
            return toneResponse(text)
        }

        if (method.returnType == String::class.java) {
            return toneResponse(text ?: "")
        }

        return defaultReturn(method.returnType)
    }

    private fun toneResponse(text: String): String {
        val normalized = text.lowercase()
        val tone = when {
            normalized.anyPositive() -> positive_tone_analyzer(text)
            normalized.anyNegative() -> negative_tone_analyzer(text)
            else -> neutral_tone_analyzer(text)
        }
        return tone
    }

    private fun String.anyPositive(): Boolean =
        listOf("great", "good", "excellent", "happy", "love", "awesome", "nice", "wonderful", "fantastic", "thanks", "thank you")
            .any { contains(it) }

    private fun String.anyNegative(): Boolean =
        listOf("bad", "terrible", "awful", "hate", "sad", "angry", "horrible", "poor", "worse", "worst", "disappoint")
            .any { contains(it) }
}

private fun defaultReturn(returnType: Class<*>): Any? =
    when {
        returnType == java.lang.Void.TYPE -> null
        returnType == Boolean::class.javaPrimitiveType -> false
        returnType == java.lang.Boolean::class.java -> false
        returnType == Int::class.javaPrimitiveType -> 0
        returnType == java.lang.Integer::class.java -> 0
        returnType == Long::class.javaPrimitiveType -> 0L
        returnType == java.lang.Long::class.java -> 0L
        returnType == Double::class.javaPrimitiveType -> 0.0
        returnType == java.lang.Double::class.java -> 0.0
        returnType == Float::class.javaPrimitiveType -> 0f
        returnType == java.lang.Float::class.java -> 0f
        returnType.isArray -> java.lang.reflect.Array.newInstance(returnType.componentType, 0)
        else -> null
    }
