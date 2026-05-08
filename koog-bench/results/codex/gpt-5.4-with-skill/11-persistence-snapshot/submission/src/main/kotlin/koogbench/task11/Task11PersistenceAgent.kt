package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import koogbench.benchAgentConfigWithRealModel

private fun snapshotStrategy() = strategy<String, String>("task11-persistence-snapshot") {
    val checkpointInput by node<String, String> { input ->
        input
    }

    val checkpointResponse by node<String, String> { input ->
        "Persistence snapshot completed for input: $input"
    }

    edge(nodeStart forwardTo checkpointInput)
    edge(checkpointInput forwardTo checkpointResponse)
    edge(checkpointResponse forwardTo nodeFinish)
}

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> =
    AIAgent(
        promptExecutor = executor,
        agentConfig = benchAgentConfigWithRealModel(
            systemPrompt = "Return a deterministic response that includes the original input.",
        ),
        strategy = snapshotStrategy(),
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
        }

        installExtraFeatures()
    }
