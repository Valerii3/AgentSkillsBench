package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.edge
import ai.koog.agents.core.dsl.extension.forwardTo
import ai.koog.agents.core.dsl.extension.node
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.clients.openai.OpenAIModels
import ai.koog.prompt.executor.model.PromptExecutor

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val graph = strategy<String, String>("persistence_snapshot_agent") {
        val captureInput by node<String, String>("capture_input") { input ->
            input
        }

        val annotateInput by node<String, String>("annotate_input") { input ->
            "annotated:$input"
        }

        val finalizeOutput by node<String, String>("finalize_output") { input ->
            "completed:$input"
        }

        edge(nodeStart forwardTo captureInput)
        edge(captureInput forwardTo annotateInput)
        edge(annotateInput forwardTo finalizeOutput)
        edge(finalizeOutput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = graph,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
            rollbackStrategy = RollbackStrategy.Default
        }

        installExtraFeatures()
    }
}
