package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val snapshotStrategy = strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue by node<String, String> { input ->
            "prepared:$input"
        }

        val finishCheckpointedValue by node<String, String> { intermediate ->
            "final:${intermediate.removePrefix("prepared:")}"
        }

        nodeStart then prepareCheckpointedValue then finishCheckpointedValue then nodeFinish
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = snapshotStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }
        installExtraFeatures()
    }
}
