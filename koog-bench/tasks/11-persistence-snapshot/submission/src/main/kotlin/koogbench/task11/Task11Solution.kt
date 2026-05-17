package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.agent.strategy
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfig

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val snapshotStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val checkpointInput by node<String, String>("checkpointInput") { input ->
            input
        }
        val buildResponse by node<String, String>("buildResponse") { input ->
            "Persistent snapshot response for: $input"
        }

        edge(nodeStart forwardTo checkpointInput)
        edge(checkpointInput forwardTo buildResponse)
        edge(buildResponse forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfig(
            systemPrompt = "Return deterministic responses while supporting persistence snapshots.",
            maxIterations = 8,
        ),
        strategy = snapshotStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }
        installExtraFeatures()
    }
}
