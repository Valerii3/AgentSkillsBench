package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val persistenceStorage = storage

    val graphStrategy = strategy<String, String>("persistence-snapshot") {
        val captureInput by node<String, String> { input ->
            input
        }

        val produceResult by node<String, String> { input ->
            "Original input: $input"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo produceResult)
        edge(produceResult forwardTo nodeFinish)
    }

    return GraphAIAgent(
        promptExecutor = executor,
        strategy = graphStrategy,
    ) {
        install(Persistence) {
            this.storage = persistenceStorage
            enableAutomaticPersistence = true
            rollbackStrategy = RollbackStrategy.Default
        }

        installExtraFeatures()
    }
}
