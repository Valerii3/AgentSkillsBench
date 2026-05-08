package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.node
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.ollama.OllamaModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("task11_persistence_snapshot") {
        val captureInput by node<String, String>("capture_input") { input ->
            input
        }

        val formatOutput by node<String, String>("format_output") { input ->
            "Original input: $input"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo formatOutput)
        edge(formatOutput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OllamaModels.Meta.LLAMA_3_2,
        strategy = strategy,
        maxIterations = 3,
    ) {
        install(Persistence) {
            @Suppress("UNCHECKED_CAST")
            this.storage = storage as PersistenceStorageProvider<Any?>
            enableAutomaticPersistence = true
        }
        installExtraFeatures()
    }
}
