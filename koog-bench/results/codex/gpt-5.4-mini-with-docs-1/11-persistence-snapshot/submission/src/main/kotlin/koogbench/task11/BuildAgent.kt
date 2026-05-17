package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("task11-persistence-snapshot") {
        val emitResult by node<String, String>("emitResult") { input ->
            "Processed input: $input"
        }

        edge(nodeStart forwardTo emitResult)
        edge(emitResult forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = strategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
}
