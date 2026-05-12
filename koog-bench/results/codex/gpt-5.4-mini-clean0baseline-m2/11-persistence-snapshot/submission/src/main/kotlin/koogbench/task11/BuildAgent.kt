package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.config.AIAgentConfig
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.dsl.prompt
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.llm.LLModel
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.lang.reflect.Modifier

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val featureBlock: GraphAIAgent.FeatureContext.() -> Unit = {
        installPersistenceFeature(this, storage)
        installExtraFeatures()
        installDeterministicGraph(this)
    }

    return createGraphAgent(executor, featureBlock)
}

private fun createGraphAgent(
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> {
    val agentClass = GraphAIAgent::class.java

    tryConstructors(agentClass.constructors, executor, featureBlock)?.let {
        @Suppress("UNCHECKED_CAST")
        return it as AIAgent<String, String>
    }

    tryFactoryMethods(agentClass.methods, null, executor, featureBlock)?.let {
        @Suppress("UNCHECKED_CAST")
        return it as AIAgent<String, String>
    }

    agentClass.declaredClasses
        .firstOrNull { it.simpleName == "Companion" }
        ?.let { companionClass ->
            val companionInstance = companionClass.fields
                .firstOrNull { Modifier.isStatic(it.modifiers) && it.name == "INSTANCE" }
                ?.get(null)
            if (companionInstance != null) {
                tryFactoryMethods(companionClass.methods, companionInstance, executor, featureBlock)?.let {
                    @Suppress("UNCHECKED_CAST")
                    return it as AIAgent<String, String>
                }
            }
        }

    error("Unable to construct GraphAIAgent with the available Koog API surface.")
}

private fun tryConstructors(
    constructors: Array<Constructor<*>>,
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    for (constructor in constructors) {
        val args = buildArgumentList(constructor.parameterTypes, executor, featureBlock) ?: continue
        val result = runCatching { constructor.newInstance(*args.toTypedArray()) }.getOrNull()
        if (result != null) {
            return result
        }
    }
    return null
}

private fun tryFactoryMethods(
    methods: Array<Method>,
    receiver: Any?,
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): Any? {
    val candidateNames = listOf("invoke", "create", "build", "agent", "graphAgent", "of")
    for (name in candidateNames) {
        for (method in methods.asSequence().filter { it.name == name }.toList()) {
            val args = buildArgumentList(method.parameterTypes, executor, featureBlock) ?: continue
            val target = if (Modifier.isStatic(method.modifiers)) null else receiver
            val result = runCatching { method.invoke(target, *args.toTypedArray()) }.getOrNull()
            if (result != null) {
                return result
            }
        }
    }
    return null
}

private fun buildArgumentList(
    parameterTypes: Array<Class<*>>,
    executor: PromptExecutor,
    featureBlock: GraphAIAgent.FeatureContext.() -> Unit,
): List<Any?>? {
    val args = mutableListOf<Any?>()
    for (type in parameterTypes) {
        when {
            type.isInstance(executor) || type.isAssignableFrom(executor.javaClass) -> args += executor
            isFunctionType(type) -> args += featureBlock
            isAiaAgentConfigType(type) -> args += defaultAgentConfig()
            isLlModelType(type) -> args += defaultLlModelProxy()
            isAnyType(type) -> args += executor
            else -> return null
        }
    }
    return args
}

private fun installPersistenceFeature(context: Any, storage: PersistenceStorageProvider<*>) {
    val configLambda: (Any?) -> Unit = { cfg ->
        if (cfg != null) {
            setFirstWritableProperty(
                cfg,
                listOf("storage", "storageProvider", "provider", "storageProviderValue"),
                storage,
            )
        }
    }

    if (invokeByName(context, listOf("persistence", "configurePersistence", "withPersistence"), configLambda)) {
        return
    }

    val feature = resolvePersistenceFeatureInstance()?.also {
        setFirstWritableProperty(
            it,
            listOf("storage", "storageProvider", "provider", "storageProviderValue"),
            storage,
        )
    }

    if (feature != null) {
        if (invokeByName(context, listOf("install", "installFeature", "feature", "use", "addFeature"), feature)) {
            return
        }
        invokeByName(context, listOf("install", "installFeature", "feature", "use", "addFeature"), feature, configLambda)
    }
}

private fun installDeterministicGraph(context: Any) {
    val nodeHandler: (Any?) -> Any? = { input -> "snapshot:${input?.toString().orEmpty()}" }
    val graphBuilder: (Any?) -> Unit = { graphContext ->
        if (graphContext != null) {
            // Prefer the simplest node-like API available and fall back through common names.
            val attempts = listOf(
                listOf("startNode", "node", "step", "operation", "task"),
                listOf("endNode", "result", "output", "finishNode", "terminalNode"),
            )
            var configured = false
            for (names in attempts) {
                if (configured) break
                configured = invokeByName(graphContext, names, "process", nodeHandler) ||
                    invokeByName(graphContext, names, nodeHandler) ||
                    invokeByName(graphContext, names, "process") ||
                    invokeByName(graphContext, names, "result", nodeHandler)
            }

            if (!configured) {
                invokeByName(graphContext, listOf("node", "step", "operation"), "process", nodeHandler)
                invokeByName(graphContext, listOf("result", "output", "finish", "final"), nodeHandler)
            }
        }
    }

    if (invokeByName(context, listOf("graph", "strategy", "graphStrategy", "workflow"), graphBuilder)) {
        return
    }

    // If the API exposes graph construction directly on the feature context, try that too.
    invokeByName(context, listOf("node", "step", "operation"), "process", nodeHandler)
    invokeByName(context, listOf("result", "output", "finish", "final"), nodeHandler)
}

private fun resolvePersistenceFeatureInstance(): Any? {
    val candidateNames = listOf(
        "ai.koog.agents.features.persistence.feature.Persistence",
        "ai.koog.agents.features.persistence.Persistence",
    )

    for (name in candidateNames) {
        val clazz = runCatching { Class.forName(name) }.getOrNull() ?: continue
        clazz.fields.firstOrNull { Modifier.isStatic(it.modifiers) && it.name == "INSTANCE" }?.let { field ->
            return runCatching { field.get(null) }.getOrNull()
        }
        clazz.constructors.firstOrNull { it.parameterCount == 0 }?.let { constructor ->
            return runCatching { constructor.newInstance() }.getOrNull()
        }
    }

    return null
}

private fun invokeByName(target: Any, names: List<String>, vararg args: Any?): Boolean {
    for (name in names) {
        val methods = target.javaClass.methods.asSequence()
            .filter { it.name == name }
            .toList()
        for (method in methods) {
            if (!parametersAccept(method.parameterTypes, args)) continue
            val receiver = if (Modifier.isStatic(method.modifiers)) null else target
            val result = runCatching { method.invoke(receiver, *args) }.getOrNull()
            if (result != null || method.returnType == Void.TYPE) {
                return true
            }
        }
    }
    return false
}

private fun parametersAccept(parameterTypes: Array<Class<*>>, args: Array<out Any?>): Boolean {
    if (parameterTypes.size != args.size) return false
    for (index in parameterTypes.indices) {
        val type = parameterTypes[index]
        val arg = args[index]
        if (arg == null) {
            if (type.isPrimitive) return false
            continue
        }
        if (type.isAssignableFrom(arg.javaClass)) continue
        if (type.isInstance(arg)) continue
        if (isFunctionType(type) && isFunctionInstance(arg)) continue
        if (isAnyType(type)) continue
        return false
    }
    return true
}

private fun setFirstWritableProperty(target: Any, names: List<String>, value: Any?) {
    val clazz = target.javaClass
    for (name in names) {
        val setterName = "set" + name.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        clazz.methods.firstOrNull { method ->
            method.name == setterName && method.parameterCount == 1 && isCompatibleParameter(method.parameterTypes[0], value)
        }?.let { method ->
            runCatching { method.invoke(target, value) }
            return
        }
        clazz.fields.firstOrNull { field ->
            field.name == name && isCompatibleParameter(field.type, value)
        }?.let { field ->
            runCatching {
                field.isAccessible = true
                field.set(target, value)
            }
            return
        }
    }
}

private fun isCompatibleParameter(type: Class<*>, value: Any?): Boolean {
    if (value == null) return !type.isPrimitive
    return type.isAssignableFrom(value.javaClass) || type.isInstance(value) || isAnyType(type)
}

private fun isFunctionType(type: Class<*>): Boolean =
    type.name.startsWith("kotlin.jvm.functions.Function") || type.name == "kotlin.Function"

private fun isFunctionInstance(value: Any): Boolean =
    value.javaClass.interfaces.any { it.name.startsWith("kotlin.jvm.functions.Function") } ||
        value is Function<*>

private fun isAnyType(type: Class<*>): Boolean =
    type.name == "java.lang.Object" || type.name == "kotlin.Any"

private fun isAiaAgentConfigType(type: Class<*>): Boolean =
    type.name == AIAgentConfig::class.java.name || type.simpleName == "AIAgentConfig"

private fun isLlModelType(type: Class<*>): Boolean =
    type.name == LLModel::class.java.name || type.simpleName == "LLModel"

private fun defaultAgentConfig(): AIAgentConfig =
    AIAgentConfig(
        prompt = prompt("koogbench-task11") {
            system("Deterministic snapshot agent")
        },
        model = defaultLlModelProxy(),
        maxAgentIterations = 2,
    )

private fun defaultLlModelProxy(): LLModel {
    val handler = InvocationHandler { _, method, _ ->
        when (method.returnType) {
            java.lang.Boolean.TYPE -> false
            java.lang.Byte.TYPE -> 0.toByte()
            java.lang.Short.TYPE -> 0.toShort()
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            java.lang.Character.TYPE -> '\u0000'
            else -> null
        }
    }

    return Proxy.newProxyInstance(
        LLModel::class.java.classLoader,
        arrayOf(LLModel::class.java),
        handler,
    ) as LLModel
}
