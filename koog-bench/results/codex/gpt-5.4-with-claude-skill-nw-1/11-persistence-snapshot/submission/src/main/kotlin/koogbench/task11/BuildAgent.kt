package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Constructor
import java.util.function.Function
import java.util.function.Predicate
import kotlin.jvm.functions.Function1

@Suppress("UNCHECKED_CAST")
fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphStrategy = buildDeterministicGraphStrategy()
    val init = createFeatureInitializer(storage, installExtraFeatures)

    val graphAgent = instantiateGraphAgent(
        executor = executor,
        graphStrategy = graphStrategy,
        init = init,
    )

    return graphAgent as AIAgent<String, String>
}

private fun buildDeterministicGraphStrategy(): Any {
    val graphStrategyClass = loadClass(
        "ai.koog.agents.core.agent.AIAgentGraphStrategy",
        "ai.koog.agents.core.agent.graph.AIAgentGraphStrategy",
        "ai.koog.agents.core.graph.AIAgentGraphStrategy",
        "ai.koog.agents.core.graph.builder.AIAgentGraphStrategy",
        "ai.koog.agents.core.dsl.builder.AIAgentGraphStrategy",
        "ai.koog.agents.core.agent.builder.AIAgentGraphStrategy",
        "ai.koog.agents.core.agent.strategy.AIAgentGraphStrategy",
    )
    val edgeClass = loadClass(
        "ai.koog.agents.core.agent.AIAgentEdge",
        "ai.koog.agents.core.agent.graph.AIAgentEdge",
        "ai.koog.agents.core.graph.AIAgentEdge",
        "ai.koog.agents.core.graph.builder.AIAgentEdge",
        "ai.koog.agents.core.dsl.builder.AIAgentEdge",
        "ai.koog.agents.core.agent.builder.AIAgentEdge",
        "ai.koog.agents.core.agent.strategy.AIAgentEdge",
    )

    val graphBuilder = callStatic(graphStrategyClass, "builder", "persistence-snapshot-agent")
    invokeBest(graphBuilder, "withInput", String::class.java)
    invokeBest(graphBuilder, "withOutput", String::class.java)

    val nodeStart = readProperty(graphBuilder, "nodeStart")
    val nodeFinish = readProperty(graphBuilder, "nodeFinish")

    val edgeBuilder = callStatic(edgeClass, "builder")
    invokeBest(edgeBuilder, "from", nodeStart)
    invokeBest(edgeBuilder, "to", nodeFinish)
    invokeIfPresent(edgeBuilder, "onCondition", Predicate<Any> { true })
    invokeBest(
        edgeBuilder,
        "transformed",
        Function<Any, String> { input -> "Completed persistence snapshot for: $input" },
    )

    val edge = invokeBest(edgeBuilder, "build")
    invokeBest(graphBuilder, "edge", edge)

    return invokeBest(graphBuilder, "build")
}

private fun createFeatureInitializer(
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): Function1<Any, Unit> {
    return Function1 { ctx ->
        installPersistence(ctx, storage)
        installExtraFeatures.invoke(ctx as GraphAIAgent.FeatureContext)
    }
}

private fun installPersistence(
    featureContext: Any,
    storage: PersistenceStorageProvider<*>,
) {
    val persistenceClass = loadClass(
        "ai.koog.agents.snapshot.feature.Persistence",
        "ai.koog.agents.features.persistence.feature.Persistence",
        "ai.koog.agents.snapshot.Persistence",
        "ai.koog.agents.features.persistence.Persistence",
    )
    val persistenceFeature = kotlinObjectOrStaticField(persistenceClass, "Feature")

    val configLambda = Function1<Any, Unit> { config ->
        invokeSetterLike(config, "storage", storage)
    }

    invokeBest(featureContext, "install", persistenceFeature, configLambda)
}

private fun instantiateGraphAgent(
    executor: PromptExecutor,
    graphStrategy: Any,
    init: Function1<Any, Unit>,
): Any {
    val ctors = GraphAIAgent::class.java.declaredConstructors.sortedBy { it.parameterCount }

    for (ctor in ctors) {
        val args = buildConstructorArgs(ctor, executor, graphStrategy, init) ?: continue
        try {
            ctor.isAccessible = true
            return ctor.newInstance(*args)
        } catch (_: Throwable) {
        }
    }

    error("Unable to construct GraphAIAgent with the available Koog runtime constructors.")
}

private fun buildConstructorArgs(
    ctor: Constructor<*>,
    executor: PromptExecutor,
    graphStrategy: Any,
    init: Function1<Any, Unit>,
): Array<Any?>? {
    val args = arrayOfNulls<Any?>(ctor.parameterCount)

    for ((index, parameter) in ctor.parameterTypes.withIndex()) {
        args[index] = when {
            parameter.isAssignableFrom(PromptExecutor::class.java) -> executor
            parameter.isAssignableFrom(graphStrategy.javaClass) -> graphStrategy
            parameter.name == Function1::class.java.name -> init
            parameter.name == "kotlin.jvm.functions.Function1" -> init
            parameter == Int::class.javaPrimitiveType || parameter == Int::class.javaObjectType -> 16
            parameter == Boolean::class.javaPrimitiveType || parameter == Boolean::class.javaObjectType -> false
            parameter == String::class.java -> ""
            parameter.name.endsWith("DefaultConstructorMarker") -> return null
            else -> return null
        }
    }

    return args
}

private fun loadClass(vararg names: String): Class<*> {
    for (name in names) {
        try {
            return Class.forName(name)
        } catch (_: ClassNotFoundException) {
        }
    }
    error("Unable to load any of the candidate classes: ${names.joinToString()}")
}

private fun kotlinObjectOrStaticField(clazz: Class<*>, fallbackField: String): Any {
    return runCatching { readStaticField(clazz, "INSTANCE") }.getOrElse {
        runCatching { readStaticField(clazz, fallbackField) }.getOrElse {
            clazz
        }
    }
}

private fun readProperty(receiver: Any, name: String): Any {
    val getterName = "get${name.replaceFirstChar(Char::titlecaseChar)}"

    try {
        return invokeBest(receiver, getterName)
    } catch (_: Throwable) {
    }

    try {
        val field = receiver.javaClass.getField(name)
        field.isAccessible = true
        return field.get(receiver)
    } catch (_: Throwable) {
    }

    try {
        val field = receiver.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.get(receiver)
    } catch (_: Throwable) {
    }

    error("Unable to read property '$name' from ${receiver.javaClass.name}")
}

private fun readStaticField(receiverClass: Class<*>, name: String): Any {
    val field = runCatching { receiverClass.getField(name) }.getOrNull()
        ?: runCatching { receiverClass.getDeclaredField(name) }.getOrNull()
        ?: error("Missing static field '$name' on ${receiverClass.name}")

    field.isAccessible = true
    return field.get(null)
}

private fun invokeSetterLike(receiver: Any, propertyName: String, value: Any) {
    val setterName = "set${propertyName.replaceFirstChar(Char::titlecaseChar)}"
    if (runCatching { invokeBest(receiver, setterName, value) }.isSuccess) {
        return
    }

    val field = runCatching { receiver.javaClass.getField(propertyName) }.getOrNull()
        ?: runCatching { receiver.javaClass.getDeclaredField(propertyName) }.getOrNull()
        ?: error("Unable to configure property '$propertyName' on ${receiver.javaClass.name}")

    field.isAccessible = true
    field.set(receiver, value)
}

private fun invokeIfPresent(receiver: Any, name: String, vararg args: Any): Any? {
    return runCatching { invokeBest(receiver, name, *args) }.getOrNull()
}

private fun callStatic(receiverClass: Class<*>, name: String, vararg args: Any): Any {
    val methods = receiverClass.methods.filter { it.name == name && it.parameterCount == args.size } +
        receiverClass.declaredMethods.filter { it.name == name && it.parameterCount == args.size }

    for (method in methods.distinct()) {
        if (argumentsMatch(method.parameterTypes, args)) {
            method.isAccessible = true
            return method.invoke(null, *args)
        }
    }

    error("Unable to call static method '$name' on ${receiverClass.name}")
}

private fun invokeBest(receiver: Any, name: String, vararg args: Any): Any {
    val methods = receiver.javaClass.methods.filter { it.name == name && it.parameterCount == args.size } +
        receiver.javaClass.declaredMethods.filter { it.name == name && it.parameterCount == args.size }

    for (method in methods.distinct()) {
        if (argumentsMatch(method.parameterTypes, args)) {
            method.isAccessible = true
            return method.invoke(receiver, *args)
        }
    }

    error("Unable to call method '$name' on ${receiver.javaClass.name}")
}

private fun argumentsMatch(parameterTypes: Array<Class<*>>, args: Array<out Any>): Boolean {
    return parameterTypes.zip(args).all { (parameterType, arg) ->
        wrap(parameterType).isAssignableFrom(arg.javaClass)
    }
}

private fun wrap(clazz: Class<*>): Class<*> =
    when (clazz) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        else -> clazz
    }
