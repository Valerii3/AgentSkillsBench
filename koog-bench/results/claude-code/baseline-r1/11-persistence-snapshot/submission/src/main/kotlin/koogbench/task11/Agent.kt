package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.PersistenceConfig
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    return GraphAIAgent.create<String, String> {
        // Configure the agent executor
        setExecutor(executor)

        // Install Persistence feature with provided storage
        installPersistence(PersistenceConfig(storageProvider = storage))

        // Define a simple graph node that processes the input
        node("process") { input ->
            "Result: $input"
        }

        // Set the starting node
        start("process")

        // Install extra features provided by the caller
        installExtraFeatures()
    }
}
