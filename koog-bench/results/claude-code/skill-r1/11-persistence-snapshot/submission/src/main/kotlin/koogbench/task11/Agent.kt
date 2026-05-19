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
    val agent = GraphAIAgent.Builder<String, String>()
        .name("PersistenceSnapshotAgent")
        .executor(executor)
        .addNode("start") { input: String ->
            input
        }
        .addNode("process") { input: String ->
            "Processed: $input"
        }
        .addEdge("start", "process")
        .setInitialNode("start")
        .setFinalNode("process")
        .installFeatures {
            // Install persistence feature with the provided storage
            persistence {
                storage(storage)
            }
            // Install extra features passed in
            installExtraFeatures()
        }
        .build()

    return agent
}
