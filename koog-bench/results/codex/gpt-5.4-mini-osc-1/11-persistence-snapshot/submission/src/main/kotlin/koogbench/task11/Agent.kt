package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor

private fun snapshotStrategy() = strategy<String, String>("snapshot-demo") {
    val prepareCheckpointedValue by node<String, String>("prepareCheckpointedValue") { input ->
        "prepared<$input>"
    }

    val finishCheckpointedValue by node<String, String>("finishCheckpointedValue") { input ->
        "final<$input>"
    }

    edge(nodeStart forwardTo prepareCheckpointedValue)
    edge(prepareCheckpointedValue forwardTo finishCheckpointedValue)
    edge(finishCheckpointedValue forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> = AIAgent(
    promptExecutor = executor,
    llmModel = OllamaModels.Meta.LLAMA_3_2,
    strategy = snapshotStrategy(),
) {
    install(Persistence) {
        this.storage = storage
        enableAutomaticPersistence = true
    }

    installExtraFeatures()
}
