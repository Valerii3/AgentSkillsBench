package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.buildAIAgent
import ai.koog.agents.core.agent.graph.nodeFinish
import ai.koog.agents.core.agent.graph.strategy
import ai.koog.agents.snapshot.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit,
): AIAgent<String, String> = buildAIAgent(executor) {
    install(Persistence) {
        this.storage = storage
    }
    installExtraFeatures()

    strategy<String, String>("snapshot-demo") {
        val prepareCheckpointedValue = node<String, String>("prepareCheckpointedValue") { input ->
            "prepared:$input"
        }

        val finishCheckpointedValue = node<String, String>("finishCheckpointedValue") { prepared ->
            "final result for ${'$'}prepared"
        }

        edge(from = start, to = prepareCheckpointedValue)
        edge(from = prepareCheckpointedValue, to = finishCheckpointedValue)
        edge(from = finishCheckpointedValue, to = nodeFinish())
    }
}
