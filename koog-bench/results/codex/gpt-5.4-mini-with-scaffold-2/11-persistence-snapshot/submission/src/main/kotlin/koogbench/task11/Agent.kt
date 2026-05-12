package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

private val task11Strategy = strategy<String, String>("task11-persistent-graph") {
    val echo by node<String, String> { input ->
        "echo: $input"
    }

    edge(nodeStart forwardTo echo)
    edge(echo forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val persistenceStorage = storage

    return AIAgent(
        promptExecutor = executor,
        strategy = task11Strategy,
    ) {
        install(Persistence) {
            this.storage = persistenceStorage
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
}
