package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.*
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

private val persistenceFeatureClassNames = listOf(
    "ai.koog.agents.features.persistence.feature.Persistence",
    "ai.koog.agents.features.persistence.Persistence",
)

private val persistenceStorageSetterNames = listOf(
    "setStorage",
    "setStorageProvider",
    "setCheckpointStorage",
    "setCheckpointStorageProvider",
    "setProvider",
)

private val persistenceStorageFieldNames = listOf(
    "storage",
    "storageProvider",
    "checkpointStorage",
    "checkpointStorageProvider",
    "provider",
)

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        strategy = strategy<String, String>("persistence-snapshot") {
            val renderResult = node<String, String>("render-result") { input ->
                "Snapshot persisted for input: $input"
            }

            edge(nodeStart forwardTo renderResult)
            edge(renderResult forwardTo nodeFinish)
        },
    ) {
        installPersistenceFeature(storage)
        installExtraFeatures()
    }

private fun GraphAIAgent.FeatureContext.installPersistenceFeature(
    storage: PersistenceStorageProvider<*>,
) {
    val persistenceFeature = persistenceFeatureClassNames
        .asSequence()
        .mapNotNull(::loadSingletonObject)
        .firstOrNull()
        ?: error("Unable to locate Koog Persistence feature")

    val installMethod = this::class.java.methods.firstOrNull { method ->
        method.name == "install" && method.parameterCount == 2
    } ?: error("Unable to locate GraphAIAgent feature installer")

    installMethod.invoke(
        this,
        persistenceFeature,
        { config: Any -> configurePersistenceStorage(config, storage) },
    )
}

private fun loadSingletonObject(className: String): Any? {
    val javaClass = runCatching { Class.forName(className) }.getOrNull() ?: return null
    return runCatching { javaClass.getField("INSTANCE").get(null) }.getOrNull()
}

private fun configurePersistenceStorage(
    config: Any,
    storage: PersistenceStorageProvider<*>,
) {
    val setter = config::class.java.methods.firstOrNull { method ->
        method.name in persistenceStorageSetterNames && method.parameterCount == 1
    }
    if (setter != null) {
        setter.invoke(config, storage)
        return
    }

    for (fieldName in persistenceStorageFieldNames) {
        val field = findField(config::class.java, fieldName) ?: continue
        field.isAccessible = true
        field.set(config, storage)
        return
    }

    error("Unable to configure persistence storage on ${config::class.qualifiedName}")
}

private fun findField(type: Class<*>, name: String): java.lang.reflect.Field? {
    var current: Class<*>? = type
    while (current != null) {
        val field = runCatching { current.getDeclaredField(name) }.getOrNull()
        if (field != null) {
            return field
        }
        current = current.superclass
    }
    return null
}
