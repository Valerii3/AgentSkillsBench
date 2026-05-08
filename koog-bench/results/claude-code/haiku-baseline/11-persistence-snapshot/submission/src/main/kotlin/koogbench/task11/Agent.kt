package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.graph.Graph
import ai.koog.agents.features.persistence.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    // Build a simple graph with one node that returns the input
    val graph = Graph.builder<String, String>()
        .addNode("process") { input: String -> input }
        .setEntryPoint("process")
        .setExitPoint("process")
        .build()

    // Build and return the agent with persistence enabled
    return GraphAIAgent.builder(graph, executor)
        .installFeatures { featureContext ->
            featureContext.install(Persistence.feature(storage))
            installExtraFeatures(featureContext)
        }
        .build()
}
