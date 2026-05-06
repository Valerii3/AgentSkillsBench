package koogbench.task07

import ai.koog.agents.chatMemory.feature.ChatHistoryProvider
import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import kotlin.jvm.functions.Function1

private const val SYSTEM_PROMPT = "You are a concise assistant."

fun buildAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agent = createGraphAgent(executor, historyProvider, installExtraFeatures)
    @Suppress("UNCHECKED_CAST")
    return agent as AIAgent<String, String>
}

private fun createGraphAgent(
    executor: PromptExecutor,
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    val graphAgentClass = GraphAIAgent::class.java
    val constructors = graphAgentClass.constructors.sortedWith(
        compareByDescending<Constructor<*>> { it.parameterCount }
            .thenBy { it.parameterTypes.joinToString(separator = ",") { type -> type.name } }
    )

    val featureBlock = buildFeatureBlock(historyProvider, installExtraFeatures)

    for (constructor in constructors) {
        val args = buildConstructorArgs(constructor, executor, featureBlock)
            ?: continue
        return constructor.newInstance(*args)
    }

    error("Unable to construct GraphAIAgent with the available runtime constructors.")
}

private fun buildConstructorArgs(
    constructor: Constructor<*>,
    executor: PromptExecutor,
    featureBlock: Any,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(constructor.parameterCount)
    var sawExecutor = false

    constructor.parameterTypes.forEachIndexed { index, parameterType ->
        val value = when {
            parameterType.isInstance(executor) -> {
                sawExecutor = true
                executor
            }
            parameterType.isInstance(featureBlock) || isFeatureBlockType(parameterType) -> featureBlock
            parameterType.name == "ai.koog.agents.core.agent.config.AIAgentConfig" -> createAgentConfig()
            parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 20
            parameterType == java.lang.Long.TYPE || parameterType == Long::class.javaObjectType -> 20L
            parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
            parameterType == String::class.java -> SYSTEM_PROMPT
            parameterType.isEnum -> parameterType.enumConstants.firstOrNull()
            else -> synthesizeByTypeName(parameterType.name)
        } ?: return null
        args[index] = value
    }

    return if (sawExecutor || constructor.parameterCount == 0) args else null
}

private fun isFeatureBlockType(type: Class<*>): Boolean {
    val name = type.name
    return name == "kotlin.jvm.functions.Function1" ||
        name.startsWith("kotlin.jvm.functions.Function") ||
        name.contains("FeatureContext")
}

private fun createAgentConfig(): Any? {
    val configClass = runCatching { Class.forName("ai.koog.agents.core.agent.config.AIAgentConfig") }.getOrNull()
        ?: return null

    val constructors = configClass.constructors.sortedBy { it.parameterCount }
    for (constructor in constructors) {
        val args = arrayOfNulls<Any?>(constructor.parameterCount)
        var ok = true
        constructor.parameterTypes.forEachIndexed { index, parameterType ->
            args[index] = when {
                parameterType == String::class.java -> SYSTEM_PROMPT
                parameterType.name == "ai.koog.prompt.prompt.Prompt" ||
                    parameterType.name == "ai.koog.prompt.dsl.Prompt" ||
                    parameterType.name.endsWith(".Prompt") -> createPrompt()
                parameterType.name == "ai.koog.prompt.llm.LLModel" -> synthesizeLlmModel(parameterType)
                parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 20
                parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
                else -> null
            }
            if (args[index] == null && parameterType.isPrimitive) {
                ok = false
                return@forEachIndexed
            }
        }
        if (!ok) continue
        return runCatching { constructor.newInstance(*args) }.getOrNull()
    }

    return null
}

private fun createPrompt(): Any? {
    return runCatching {
        val promptFunction = Class.forName("ai.koog.prompt.dsl.PromptKt")
            .methods
            .firstOrNull { it.name == "prompt" }
            ?: return@runCatching null
        val args = arrayOfNulls<Any?>(promptFunction.parameterCount)
        for (i in args.indices) {
            args[i] = when (val type = promptFunction.parameterTypes[i]) {
                String::class.java -> "task07"
                else -> null
            }
        }
        promptFunction.invoke(null, *args)
    }.getOrNull()
}

private fun synthesizeLlmModel(parameterType: Class<*>): Any? {
    if (!parameterType.isInterface) return null
    val classLoader = parameterType.classLoader ?: return null
    return java.lang.reflect.Proxy.newProxyInstance(
        classLoader,
        arrayOf(parameterType)
    ) { _, method, _ -> defaultValue(method.returnType) }
}

private fun synthesizeByTypeName(typeName: String): Any? {
    return when {
        typeName.contains("ChatMemory", ignoreCase = true) -> instantiateByName(typeName)
        typeName.contains("Feature", ignoreCase = true) -> instantiateByName(typeName)
        typeName.contains("Provider", ignoreCase = true) -> instantiateByName(typeName)
        else -> instantiateByName(typeName)
    }
}

private fun instantiateByName(typeName: String): Any? {
    val clazz = runCatching { Class.forName(typeName) }.getOrNull() ?: return null
    return when {
        clazz.isEnum -> clazz.enumConstants.firstOrNull()
        clazz == String::class.java -> SYSTEM_PROMPT
        clazz.isInterface -> java.lang.reflect.Proxy.newProxyInstance(
            clazz.classLoader ?: Thread.currentThread().contextClassLoader,
            arrayOf(clazz)
        ) { _, method, _ -> defaultValue(method.returnType) }
        else -> runCatching {
            val ctor = clazz.declaredConstructors.minByOrNull { it.parameterCount } ?: return@runCatching null
            ctor.isAccessible = true
            val args = arrayOfNulls<Any?>(ctor.parameterCount)
            ctor.parameterTypes.forEachIndexed { index, parameterType ->
                args[index] = when {
                    parameterType == String::class.java -> SYSTEM_PROMPT
                    parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 0
                    parameterType == java.lang.Long.TYPE || parameterType == Long::class.javaObjectType -> 0L
                    parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
                    parameterType.isEnum -> parameterType.enumConstants.firstOrNull()
                    else -> null
                }
            }
            ctor.newInstance(*args)
        }.getOrNull()
    }
}

private fun defaultValue(returnType: Class<*>): Any? {
    return when {
        returnType == java.lang.Boolean.TYPE -> false
        returnType == java.lang.Byte.TYPE -> 0.toByte()
        returnType == java.lang.Short.TYPE -> 0.toShort()
        returnType == java.lang.Integer.TYPE -> 0
        returnType == java.lang.Long.TYPE -> 0L
        returnType == java.lang.Float.TYPE -> 0f
        returnType == java.lang.Double.TYPE -> 0.0
        returnType == java.lang.Character.TYPE -> '\u0000'
        returnType == String::class.java -> ""
        returnType == Void.TYPE -> null
        returnType.isInterface -> java.lang.reflect.Proxy.newProxyInstance(
            returnType.classLoader ?: Thread.currentThread().contextClassLoader,
            arrayOf(returnType)
        ) { _, method, _ -> defaultValue(method.returnType) }
        else -> null
    }
}

private fun buildFeatureBlock(
    historyProvider: ChatHistoryProvider,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Any {
    return java.lang.reflect.Proxy.newProxyInstance(
        GraphAIAgent.FeatureContext::class.java.classLoader ?: Thread.currentThread().contextClassLoader,
        arrayOf(Function1::class.java)
    ) { _, method, args ->
        when (method.name) {
            "invoke" -> {
                val context = args?.firstOrNull()
                if (context != null) {
                    installChatMemory(context, historyProvider)
                    invokeExtraFeatures(context, installExtraFeatures)
                }
                kotlin.Unit
            }
            else -> defaultValue(method.returnType)
        }
    }
}

private fun installChatMemory(context: Any, historyProvider: ChatHistoryProvider) {
    val contextClass = context.javaClass
    val candidates = contextClass.methods.filter { method ->
        method.name.contains("install", ignoreCase = true) ||
            method.name.contains("feature", ignoreCase = true) ||
            method.name.contains("add", ignoreCase = true)
    }

    val chatMemoryClass = runCatching { Class.forName("ai.koog.agents.chatMemory.feature.ChatMemory") }.getOrNull()
    val chatMemoryInstance = chatMemoryClass?.let { instantiateFeatureObject(it) }

    for (method in candidates) {
        val args = buildFeatureArgs(method, chatMemoryClass, chatMemoryInstance, historyProvider)
        if (args != null) {
            runCatching {
                method.isAccessible = true
                method.invoke(context, *args)
            }.onSuccess { return }
        }
    }
}

private fun buildFeatureArgs(
    method: Method,
    chatMemoryClass: Class<*>?,
    chatMemoryInstance: Any?,
    historyProvider: ChatHistoryProvider,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(method.parameterCount)
    method.parameterTypes.forEachIndexed { index, parameterType ->
        args[index] = when {
            chatMemoryInstance != null && parameterType.isInstance(chatMemoryInstance) -> chatMemoryInstance
            chatMemoryClass != null && parameterType.isAssignableFrom(chatMemoryClass) -> chatMemoryInstance
            parameterType.isInstance(historyProvider) -> historyProvider
            parameterType.name == "ai.koog.agents.chatMemory.feature.ChatHistoryProvider" -> historyProvider
            parameterType.name == "kotlin.jvm.functions.Function1" -> ({ _: Any? -> null } as Any)
            parameterType == String::class.java -> SYSTEM_PROMPT
            else -> synthesizeByTypeName(parameterType.name)
        } ?: return null
    }
    return args
}

private fun instantiateFeatureObject(clazz: Class<*>): Any? {
    return when {
        clazz.isEnum -> clazz.enumConstants.firstOrNull()
        else -> runCatching {
            val field = clazz.fields.firstOrNull { Modifier.isStatic(it.modifiers) && it.type == clazz }
            field?.get(null) ?: clazz.declaredConstructors.minByOrNull { it.parameterCount }?.let { ctor ->
                ctor.isAccessible = true
                val args = arrayOfNulls<Any?>(ctor.parameterCount)
                ctor.parameterTypes.forEachIndexed { index, parameterType ->
                    args[index] = when {
                        parameterType == String::class.java -> SYSTEM_PROMPT
                        parameterType == java.lang.Integer.TYPE || parameterType == Int::class.javaObjectType -> 0
                        parameterType == java.lang.Boolean.TYPE || parameterType == Boolean::class.javaObjectType -> false
                        parameterType.isEnum -> parameterType.enumConstants.firstOrNull()
                        else -> null
                    }
                }
                ctor.newInstance(*args)
            }
        }.getOrNull()
    }
}

private fun invokeExtraFeatures(
    context: Any,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
) {
    runCatching {
        val featureContext = context as? GraphAIAgent.FeatureContext ?: return
        installExtraFeatures(featureContext)
    }
}
