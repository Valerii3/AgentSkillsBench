package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.ollama.client.OllamaModels

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val appendInput by node<String, String>("appendInput") { input ->
            "checkpointed input: $input"
        }

        edge(nodeStart forwardTo appendInput)
        edge(appendInput forwardTo nodeFinish)
    }

    val persistenceStorage = storage

    return AIAgent(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        strategy = agentStrategy,
    ) {
        install(Persistence) {
            enableAutomaticPersistence = true
            storage = persistenceStorage
        }
        installExtraFeatures()
    }
}
