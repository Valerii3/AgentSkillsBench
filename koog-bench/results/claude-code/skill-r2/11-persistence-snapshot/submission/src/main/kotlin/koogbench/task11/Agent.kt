package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.builder.graphBuilder
import ai.koog.agents.core.graph.builder.nodeBuilder
import ai.koog.agents.snapshot.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graph = graphBuilder<String, String> {
        node(
            nodeBuilder<String, String>("input") {
                action = { state -> state }
            }
        )
        node(
            nodeBuilder<String, String>("process") {
                action = { state -> state }
            }
        )

        flow("input", "process")
    }

    return GraphAIAgent(graph) {
        install(Persistence(storage))
        installExtraFeatures()
    }
}
