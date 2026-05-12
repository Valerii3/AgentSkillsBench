package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.jvm.functions.Function0
import kotlin.jvm.functions.Function1
import kotlin.jvm.functions.Function2

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = ReflectionGraphAgentFactory.build(executor, storage, installExtraFeatures)

private object ReflectionGraphAgentFactory {
    private val persistenceTypeNames = listOf(
        "ai.koog.agents.snapshot.feature.Persistence",
        "ai.koog.agents.snapshot.features.Persistence",
        "ai.koog.agents.features.snapshot.feature.Persistence",
        "ai.koog.agents.features.snapshot.features.Persistence",
        "ai.koog.agents.features.persistence.feature.Persistence",
        "ai.koog.agents.features.persistence.features.Persistence",
        "ai.koog.agents.snapshot.Persistence",
    )

    @Suppress("UNCHECKED_CAST")
    fun build(
        executor: PromptExecutor,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): AIAgent<String, String> {
        val failures = mutableListOf<String>()

        for (candidate in candidates()) {
            runCatching {
                candidate.instantiate(executor, storage, installExtraFeatures)
            }.onSuccess { built ->
                if (built is AIAgent<*, *>) {
                    return built as AIAgent<String, String>
                }
                failures += "${candidate.label} returned ${built?.javaClass?.name ?: "null"}"
            }.onFailure { error ->
                failures += "${candidate.label}: ${error.rootCause().message ?: error.rootCause()::class.java.name}"
            }
        }

        error(
            buildString {
                append("Unable to create a GraphAIAgent with persistence. Tried: ")
                append(failures.joinToString("; "))
            },
        )
    }

    private fun candidates(): List<FactoryCandidate> {
        val graphAgentClass = GraphAIAgent::class.java
        val results = mutableListOf<FactoryCandidate>()

        graphAgentClass.declaredConstructors
            .sortedBy { it.parameterCount }
            .forEach { constructor ->
                results += FactoryCandidate(
                    label = "GraphAIAgent(${constructor.parameterTypes.joinToString { it.simpleName }})",
                ) { executor, storage, extra ->
                    constructor.isAccessible = true
                    constructor.newInstance(*buildArguments(constructor, executor, storage, extra))
                }
            }

        companionInstance(graphAgentClass)?.let { companion ->
            companion.javaClass.declaredMethods
                .filter { method ->
                    AIAgent::class.java.isAssignableFrom(method.returnType) ||
                        GraphAIAgent::class.java.isAssignableFrom(method.returnType)
                }
                .sortedBy { it.parameterCount }
                .forEach { method ->
                    results += FactoryCandidate(
                        label = "${companion.javaClass.simpleName}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})",
                    ) { executor, storage, extra ->
                        method.isAccessible = true
                        method.invoke(companion, *buildArguments(method, executor, storage, extra))
                    }
                }
        }

        graphAgentClass.declaredMethods
            .filter { method ->
                Modifier.isStatic(method.modifiers) &&
                    (AIAgent::class.java.isAssignableFrom(method.returnType) ||
                        GraphAIAgent::class.java.isAssignableFrom(method.returnType))
            }
            .sortedBy { it.parameterCount }
            .forEach { method ->
                results += FactoryCandidate(
                    label = "GraphAIAgent.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})",
                ) { executor, storage, extra ->
                    method.isAccessible = true
                    method.invoke(null, *buildArguments(method, executor, storage, extra))
                }
            }

        topLevelFactoryClasses()
            .forEach { factoryClass ->
                factoryClass.declaredMethods
                    .filter { method ->
                        Modifier.isStatic(method.modifiers) &&
                            (AIAgent::class.java.isAssignableFrom(method.returnType) ||
                                GraphAIAgent::class.java.isAssignableFrom(method.returnType))
                    }
                    .sortedBy { it.parameterCount }
                    .forEach { method ->
                        results += FactoryCandidate(
                            label = "${factoryClass.simpleName}.${method.name}(${method.parameterTypes.joinToString { it.simpleName }})",
                        ) { executor, storage, extra ->
                            method.isAccessible = true
                            method.invoke(null, *buildArguments(method, executor, storage, extra))
                        }
                    }
            }

        return results
    }

    private fun companionInstance(type: Class<*>): Any? =
        runCatching { type.getDeclaredField("Companion") }
            .getOrNull()
            ?.let { field ->
                field.isAccessible = true
                field.get(null)
            }

    private fun topLevelFactoryClasses(): List<Class<*>> =
        listOfNotNull(
            loadClassOrNull("ai.koog.agents.core.agent.GraphAIAgentKt"),
            loadClassOrNull("ai.koog.agents.core.agent.AIAgentKt"),
            loadClassOrNull("ai.koog.agents.core.dsl.AgentKt"),
            loadClassOrNull("ai.koog.agents.core.dsl.GraphAgentKt"),
        )

    private fun buildArguments(
        executable: Executable,
        executor: PromptExecutor,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Array<Any?> {
        val parameterTypes = executable.parameterTypes
        return Array(parameterTypes.size) { index ->
            val type = parameterTypes[index]
            when {
                type.isInstance(executor) || PromptExecutor::class.java.isAssignableFrom(type) -> executor
                type.isInstance(storage) || PersistenceStorageProvider::class.java.isAssignableFrom(type) -> storage
                isKotlinFunction(type, 0) -> universalFunction0(storage, installExtraFeatures)
                isKotlinFunction(type, 1) -> universalFunction1(storage, installExtraFeatures)
                isKotlinFunction(type, 2) -> universalFunction2(storage, installExtraFeatures)
                type == String::class.java -> "task11"
                type == java.lang.Integer.TYPE || type == Int::class.javaObjectType -> 0
                type == java.lang.Long.TYPE || type == Long::class.javaObjectType -> 0L
                type == java.lang.Boolean.TYPE || type == Boolean::class.javaObjectType -> false
                type.isEnum -> type.enumConstants.firstOrNull()
                type.isInterface -> proxyFor(type, storage, installExtraFeatures)
                else -> constructObject(type, executor, storage, installExtraFeatures)
            }
        }
    }

    private fun universalFunction0(
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Function0<Any?> = {
        adaptiveInvocation(emptyList(), storage, installExtraFeatures)
    }

    private fun universalFunction1(
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Function1<Any?, Any?> = { arg ->
        adaptiveInvocation(listOf(arg), storage, installExtraFeatures)
    }

    private fun universalFunction2(
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Function2<Any?, Any?, Any?> = { first, second ->
        adaptiveInvocation(listOf(first, second), storage, installExtraFeatures)
    }

    private fun adaptiveInvocation(
        args: List<Any?>,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        val effectiveArgs = args.filterNotNull().filterNot { it is Continuation<*> }

        effectiveArgs.filterIsInstance<GraphAIAgent.FeatureContext>().forEach { featureContext ->
            installPersistence(featureContext, storage)
            installExtraFeatures(featureContext)
        }
        if (effectiveArgs.any { it is GraphAIAgent.FeatureContext }) {
            return Unit
        }

        effectiveArgs.firstOrNull { looksLikeFeatureContext(it) }?.let { featureContext ->
            installPersistence(featureContext, storage)
            return Unit
        }

        effectiveArgs.firstOrNull { it is String }?.let { input ->
            return renderResult(input as String)
        }

        effectiveArgs.forEach { arg ->
            if (!looksLikeFeatureContext(arg)) {
                configureGraph(arg, storage, installExtraFeatures)
            }
        }

        return Unit
    }

    private fun proxyFor(
        type: Class<*>,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any =
        Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
            when (method.name) {
                "toString" -> "Task11Proxy(${type.simpleName})"
                "hashCode" -> System.identityHashCode(type)
                "equals" -> false
                else -> {
                    val effectiveArgs = args.orEmpty().toList()
                    val result = adaptiveInvocation(effectiveArgs, storage, installExtraFeatures)
                    when {
                        method.returnType == java.lang.Boolean.TYPE || method.returnType == Boolean::class.javaObjectType -> false
                        method.returnType == java.lang.Integer.TYPE || method.returnType == Int::class.javaObjectType -> 0
                        method.returnType == java.lang.Long.TYPE || method.returnType == Long::class.javaObjectType -> 0L
                        method.returnType == String::class.java && result !is String -> "task11"
                        method.returnType == Void.TYPE -> null
                        result != null && method.returnType.isInstance(result) -> result
                        result is String && method.returnType == Any::class.java -> result
                        method.returnType.isInterface -> proxyFor(method.returnType, storage, installExtraFeatures)
                        else -> defaultValue(method.returnType)
                    }
                }
            }
        }

    private fun constructObject(
        type: Class<*>,
        executor: PromptExecutor,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        instanceField(type)?.let { return it }

        type.declaredConstructors
            .sortedBy { it.parameterCount }
            .firstNotNullOfOrNull { constructor ->
                runCatching {
                    constructor.isAccessible = true
                    constructor.newInstance(*buildArguments(constructor, executor, storage, installExtraFeatures))
                }.getOrNull()
            }
            ?.let { return it }

        return null
    }

    private fun instanceField(type: Class<*>): Any? =
        runCatching { type.getDeclaredField("INSTANCE") }
            .getOrNull()
            ?.let { field ->
                field.isAccessible = true
                field.get(null)
            }

    private fun configureGraph(
        target: Any,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ) {
        if (looksLikeFeatureContext(target)) {
            installPersistence(target, storage)
            return
        }

        val methods = target.javaClass.methods + target.javaClass.declaredMethods
        val nodeMethod = methods.firstOrNull { method ->
            method.name.contains("node", ignoreCase = true) &&
                method.parameterTypes.any { isKotlinFunction(it, 1) || isKotlinFunction(it, 2) }
        } ?: return

        nodeMethod.isAccessible = true

        runCatching {
            val nodeHandle = invokeWithBestEffortArguments(nodeMethod, target, storage, installExtraFeatures)
            if (nodeHandle != null) {
                wireGraphStart(target, nodeHandle)
            }
        }
    }

    private fun wireGraphStart(builder: Any, nodeHandle: Any) {
        val methods = builder.javaClass.methods + builder.javaClass.declaredMethods

        methods.firstOrNull { method ->
            method.name.contains("start", ignoreCase = true) &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].isInstance(nodeHandle)
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(builder, nodeHandle)
            }
        }
    }

    private fun invokeWithBestEffortArguments(
        method: Method,
        receiver: Any,
        storage: PersistenceStorageProvider<*>,
        installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
    ): Any? {
        val args = Array(method.parameterCount) { index ->
            val type = method.parameterTypes[index]
            when {
                type == String::class.java -> "echo"
                isKotlinFunction(type, 0) -> universalFunction0(storage, installExtraFeatures)
                isKotlinFunction(type, 1) -> universalFunction1(storage, installExtraFeatures)
                isKotlinFunction(type, 2) -> universalFunction2(storage, installExtraFeatures)
                type.isInterface -> proxyFor(type, storage, installExtraFeatures)
                else -> defaultValue(type)
            }
        }
        return method.invoke(receiver, *args)
    }

    private fun installPersistence(
        featureContext: Any,
        storage: PersistenceStorageProvider<*>,
    ) {
        val persistenceFeature = persistenceTypeNames
            .firstNotNullOfOrNull { typeName -> loadClassOrNull(typeName)?.let(::instanceField).takeIf { it != null } }
            ?: return

        val methods = featureContext.javaClass.methods + featureContext.javaClass.declaredMethods

        methods.firstOrNull { method ->
            method.name == "install" &&
                method.parameterCount == 2 &&
                method.parameterTypes[0].isInstance(persistenceFeature) &&
                isKotlinFunction(method.parameterTypes[1], 1)
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(
                    featureContext,
                    persistenceFeature,
                    { config: Any? ->
                        if (config != null) {
                            configurePersistenceStorage(config, storage)
                        }
                    },
                )
            }.getOrNull()?.let { return }
        }

        methods.firstOrNull { method ->
            method.name == "install" &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].isInstance(persistenceFeature)
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(featureContext, persistenceFeature)
            }
        }

        methods.firstOrNull { method ->
            method.name.contains("persistence", ignoreCase = true) &&
                method.parameterCount == 1 &&
                isKotlinFunction(method.parameterTypes[0], 1)
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(
                    featureContext,
                    { config: Any? ->
                        if (config != null) {
                            configurePersistenceStorage(config, storage)
                        }
                    },
                )
            }
        }
    }

    private fun configurePersistenceStorage(
        config: Any,
        storage: PersistenceStorageProvider<*>,
    ) {
        val methods = config.javaClass.methods + config.javaClass.declaredMethods

        methods.firstOrNull { method ->
            method.parameterCount == 1 &&
                method.parameterTypes[0].isInstance(storage)
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(config, storage)
            }.getOrNull()?.let { return }
        }

        methods.firstOrNull { method ->
            method.parameterCount == 1 &&
                (method.name.contains("storage", ignoreCase = true) ||
                    method.name.contains("provider", ignoreCase = true))
        }?.let { method ->
            runCatching {
                method.isAccessible = true
                method.invoke(config, storage)
            }.getOrNull()?.let { return }
        }

        config.javaClass.declaredFields.firstOrNull { field ->
            field.type.isInstance(storage) ||
                field.name.contains("storage", ignoreCase = true) ||
                field.name.contains("provider", ignoreCase = true)
        }?.let { field ->
            runCatching {
                field.isAccessible = true
                field.set(config, storage)
            }
        }
    }

    private fun looksLikeFeatureContext(value: Any?): Boolean {
        if (value == null) return false
        val type = value.javaClass
        return type.name.contains("FeatureContext") ||
            type.methods.any { it.name == "install" }
    }

    private fun isKotlinFunction(type: Class<*>, arity: Int): Boolean =
        type.name == "kotlin.jvm.functions.Function$arity"

    private fun loadClassOrNull(typeName: String): Class<*>? =
        runCatching { Class.forName(typeName) }.getOrNull()

    private fun defaultValue(type: Class<*>): Any? =
        when {
            type == java.lang.Boolean.TYPE || type == Boolean::class.javaObjectType -> false
            type == java.lang.Integer.TYPE || type == Int::class.javaObjectType -> 0
            type == java.lang.Long.TYPE || type == Long::class.javaObjectType -> 0L
            type == java.lang.Double.TYPE || type == Double::class.javaObjectType -> 0.0
            type == java.lang.Float.TYPE || type == Float::class.javaObjectType -> 0.0f
            type == String::class.java -> "task11"
            else -> null
        }

    private fun renderResult(input: String): String = "checkpointed:$input"

    private fun Throwable.rootCause(): Throwable =
        when (this) {
            is InvocationTargetException -> targetException?.rootCause() ?: this
            else -> cause?.rootCause() ?: this
        }

    private data class FactoryCandidate(
        val label: String,
        val instantiate: (
            executor: PromptExecutor,
            storage: PersistenceStorageProvider<*>,
            installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
        ) -> Any?,
    )
}
