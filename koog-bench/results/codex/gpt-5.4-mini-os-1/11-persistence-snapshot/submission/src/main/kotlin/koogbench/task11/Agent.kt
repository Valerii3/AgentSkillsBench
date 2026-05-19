package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
import ai.koog.agents.snapshot.feature.Persistence
import ai.koog.agents.snapshot.feature.RollbackStrategy
import ai.koog.agents.snapshot.providers.PersistenceStorageProvider
import ai.koog.prompt.executor.model.PromptExecutor
import ai.koog.prompt.executor.clients.openai.OpenAIModels

fun buildAgent(
    executor: PromptExecutor,
    storage: PersistenceStorageProvider<*>,
    installExtraFeatures: GraphAIAgent.FeatureContext.() -> Unit = {},
): AIAgent<String, String> {
    val strategy = strategy<String, String>("task11-persistence-snapshot") {
        val echoInput by node<String, String> { input ->
            "Snapshot agent processed: $input"
        }

        edge(nodeStart forwardTo echoInput)
        edge(echoInput forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = strategy,
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
            rollbackStrategy = RollbackStrategy.Default
        }

        installExtraFeatures()
    }
}
