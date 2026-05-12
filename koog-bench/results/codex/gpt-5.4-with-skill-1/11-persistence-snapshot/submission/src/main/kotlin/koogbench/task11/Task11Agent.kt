package koogbench.task11

import ai.koog.agents.core.agent.AIAgent
import ai.koog.agents.core.agent.GraphAIAgent
import ai.koog.agents.core.dsl.builder.forwardTo
import ai.koog.agents.core.dsl.builder.strategy
import ai.koog.agents.core.dsl.extension.*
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
    val persistenceStrategy = strategy<String, String>("task11-persistence-snapshot") {
        val renderResult by node<String, String> { input ->
            "Checkpointed response for input: $input"
        }

        edge(nodeStart forwardTo renderResult)
        edge(renderResult forwardTo nodeFinish)
    }

    return AIAgent(
        promptExecutor = executor,
        llmModel = OpenAIModels.Chat.GPT4oMini,
        strategy = persistenceStrategy,
        systemPrompt = "Produce deterministic checkpointable responses."
    ) {
        install(Persistence) {
            this.storage = storage
            enableAutomaticPersistence = true
            rollbackStrategy = RollbackStrategy.Default
        }

        installExtraFeatures()
    }
}
