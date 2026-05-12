package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent(
        executor = executor,
        graph = {
            start<String, String>("input") {
                val original = input
                checkpoint("received-input")
                finish("processed: $original")
            }
        },
        features = {
            persistence(storage)
            installExtraFeatures()
        },
    )
}
