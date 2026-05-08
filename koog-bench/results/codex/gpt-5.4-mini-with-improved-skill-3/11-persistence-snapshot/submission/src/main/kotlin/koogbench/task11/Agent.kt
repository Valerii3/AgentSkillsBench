package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val agentStrategy = strategy<String, String>("persistence_snapshot_strategy") {
        val preserveInput by node<String, String>("preserve_input") { input ->
            input
        }

        val renderOutput by node<String, String>("render_output") { input ->
            "Completed snapshot run for input: $input"
        }

        edge(nodeStart forwardTo preserveInput)
        edge(preserveInput forwardTo renderOutput)
        edge(renderOutput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        strategy = agentStrategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
            rollbackStrategy = RollbackStrategy.Default
        }

        installExtraFeatures()
    }
}
