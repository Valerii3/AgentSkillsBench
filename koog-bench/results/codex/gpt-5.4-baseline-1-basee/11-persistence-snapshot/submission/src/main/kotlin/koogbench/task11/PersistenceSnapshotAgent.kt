package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.nodeFinish
import ai.koog.agents.core.dsl.builder.nodeStart
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.builder.edge
import ai.koog.agents.features.persistence.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graphStrategy = strategy<String, String>("persistence-snapshot") {
        val checkpointed by node<String, String> { input ->
            "checkpointed:$input"
        }
        val respond by node<String, String> { checkpoint ->
            val originalInput = checkpoint.substringAfter(':', checkpoint)
            "Persistence snapshot completed for: $originalInput"
        }

        edge(nodeStart forwardTo checkpointed)
        edge(checkpointed forwardTo respond)
        edge(respond forwardTo nodeFinish)
    }

    return GraphAIAgent(executor, graphStrategy) {
        install(Persistence) {
            assignPersistenceStorage(this, storage)
        }
        installExtraFeatures()
    }
}

private fun assignPersistenceStorage(config: Any, storage: PersistenceStorageProvider<*>) {
    val storageType = PersistenceStorageProvider::class.java

    val setter = findSetter(config.javaClass, storage.javaClass, storageType)
    if (setter != null) {
        setter.invoke(config, storage)
        return
    }

    findField(config.javaClass, storage.javaClass, storageType)?.let { field ->
        field.isAccessible = true
        field.set(config, storage)
        return
    }

    error(
        "Unable to configure Koog persistence storage on ${config.javaClass.name}; " +
            "no compatible setter or field was found.",
    )
}

private fun findSetter(
    type: Class<*>,
    concreteStorageType: Class<*>,
    providerType: Class<*>,
): Method? = type.methods
    .asSequence()
    .filter { method ->
        !Modifier.isStatic(method.modifiers) &&
            method.parameterCount == 1 &&
            method.name.startsWith("set") &&
            (method.parameterTypes[0].isAssignableFrom(concreteStorageType) ||
                method.parameterTypes[0].isAssignableFrom(providerType))
    }
    .sortedBy { methodScore(it.name) }
    .firstOrNull()

private fun findField(
    type: Class<*>,
    concreteStorageType: Class<*>,
    providerType: Class<*>,
): Field? = generateSequence(type) { it.superclass }
    .flatMap { current -> current.declaredFields.asSequence() }
    .filter { field ->
        !Modifier.isStatic(field.modifiers) &&
            (field.type.isAssignableFrom(concreteStorageType) || field.type.isAssignableFrom(providerType))
    }
    .sortedBy { fieldScore(it.name) }
    .firstOrNull()

private fun methodScore(name: String): Int = when {
    "storage" in name.lowercase() -> 0
    "provider" in name.lowercase() -> 1
    "persistence" in name.lowercase() -> 2
    else -> 10
}

private fun fieldScore(name: String): Int = when {
    "storage" in name.lowercase() -> 0
    "provider" in name.lowercase() -> 1
    "persistence" in name.lowercase() -> 2
    else -> 10
}
