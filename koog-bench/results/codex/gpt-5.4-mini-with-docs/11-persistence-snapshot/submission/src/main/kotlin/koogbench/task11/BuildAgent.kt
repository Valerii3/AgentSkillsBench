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
    val agentStrategy = strategy<String, String>("persistence-snapshot-agent") {
        val passThroughInput by node<String, String>("passThroughInput") { input ->
            input
        }

        val formatOutput by node<String, String>("formatOutput") { input ->
            "Processed input: $input"
        }

        edge(nodeStart forwardTo passThroughInput)
        edge(passThroughInput forwardTo formatOutput)
        edge(formatOutput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        strategy = agentStrategy,
    ) {
        install(Persistence) {
            enableAutomaticPersistence = true
            this.storage = storage
        }

        installExtraFeatures()
    }
}
